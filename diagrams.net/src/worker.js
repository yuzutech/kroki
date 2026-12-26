/* global XMLSerializer */
import path from 'node:path'
import { fileURLToPath, URL } from 'node:url'
// eslint-disable-next-line
import puppeteer, { Page } from 'puppeteer'
import { createSemaphore, QueueFullError } from '@kroki/browser-instance'
import { logger } from './logger.js'
import { applyNetworkPolicy, getBrowserWSEndpoint, protocolTimeout } from './browser-instance.js'

const __dirname = fileURLToPath(new URL('.', import.meta.url))

export class TimeoutError extends Error {
  constructor(timeoutDurationMs, action = 'convert') {
    super(`Timeout error: ${action} took more than ${timeoutDurationMs}ms`)
  }
}

export class SyntaxError extends Error {
  constructor(err) {
    super('Syntax error in graph', { cause: err })
    logger.debug(this)
    this.name = 'SyntaxError'
    this.message = err.message
  }
}

// Re-exported for index.js, which maps it to a 503.
export { QueueFullError }

export class Worker {
  constructor() {
    this.pageUrl =
      process.env.KROKI_DIAGRAMSNET_PAGE_URL ||
      `file://${path.join(__dirname, '..', 'assets', 'index.html')}`
    this.convertTimeout = process.env.KROKI_DIAGRAMSNET_CONVERT_TIMEOUT || '15000'
    // KROKI_DIAGRAMSNET_MAX_CONCURRENCY (6), KROKI_DIAGRAMSNET_MAX_QUEUE_SIZE (100) and
    // KROKI_DIAGRAMSNET_QUEUE_TIMEOUT (30s), see Semaphore in @kroki/browser-instance.
    this.semaphore = createSemaphore({ envPrefix: 'KROKI_DIAGRAMSNET', maxConcurrency: 6 })
  }

  /**
   * @param task
   * @returns {Promise<string|Buffer>}
   */
  async convert(task) {
    await this.semaphore.acquire()
    try {
      return await this._convert(task)
    } finally {
      this.semaphore.release()
    }
  }

  async _convert(task) {
    // Connecting and opening the page happen inside the try block: they fail
    // when Chrome has just crashed or is wedged (e.g. newPage hitting the
    // protocol timeout). Doing them outside leaked the CDP connection on every
    // such failure.
    let browser
    let page
    try {
      browser = await this._connect()
      page = await newPage(browser)
      // Must run before the first navigation: rendering the graph itself
      // loads the resources it references (an image-shape node, the document
      // background image), not just the later PNG screenshot step.
      await applyNetworkPolicy(page, { pageUrl: this.pageUrl, safeMode: task.safeMode })
      await page.setViewport({ height: 800, width: 600 })
      await this._goto(page)
      await this._harden(page)
      const evalResult = await this._eval(page, task)
      if (task.isPng) {
        return await toPNG(page, evalResult)
      }
      return evalResult
    } finally {
      try {
        await page?.close()
      } catch (err) {
        logger.warn({ err }, 'Unable to close the page')
      }
      try {
        await browser?.disconnect()
      } catch (err) {
        logger.warn({ err }, 'Unable to disconnect from the browser')
      }
    }
  }

  /**
   * @param {Page} page
   * @param {Task} task
   * @returns {Promise<string>}
   * @private
   */
  async _eval(page, task) {
    return await Promise.race([
      page
        .evaluate(
          async (source, unsafe) => {
            const resolveImage = async svg => {
              for (const img of await svg.querySelectorAll('image')) {
                if (img.attributes['xlink:href'].value.startsWith('data:')) {
                  continue
                }
                const imgBase64 = await fetch(img.attributes['xlink:href'].value).then(
                  async value => {
                    const mimeType = value.headers.get('content-type')
                    const b64img = btoa(
                      String.fromCharCode(...new Uint8Array(await value.arrayBuffer()))
                    )
                    return `data:${mimeType};base64,${b64img}`
                  }
                )
                img.setAttribute('xlink:href', imgBase64)
                img.removeAttribute('pointer-events')
              }
              return svg
            }
            const s = new XMLSerializer()
            let svgRoot = render({
              // eslint-disable-line no-undef
              xml: source,
              format: 'svg'
            }).getSvg()
            svgRoot = unsafe ? await resolveImage(svgRoot) : svgRoot
            return s.serializeToString(svgRoot)
          },
          task.source,
          task.safeMode === 'unsafe'
        )
        .catch(err => {
          throw new SyntaxError(err)
        }),
      new Promise((_resolve, reject) =>
        setTimeout(() => reject(new TimeoutError(this.convertTimeout)), this.convertTimeout)
      )
    ])
  }

  /**
   * @param {Page} page
   * @returns {Promise<HTTPResponse|null>}
   * @private
   */
  async _goto(page) {
    return await page.goto(this.pageUrl)
  }

  /**
   * Hardens the draw.io export page before it decodes the diagram.
   *
   * Done from here, and not in the assets, because import.sh overwrites them
   * with the upstream files on every draw.io update.
   *
   * @param {Page} page
   * @returns {Promise<void>}
   * @private
   */
  async _harden(page) {
    await page.evaluate(() => {
      /* global mxStencilRegistry, mxObjectCodec, mxCodec */
      // By default, the first use of a shape evaluates the scripts listed for
      // its library in mxStencilRegistry.libraries. The shapes are loaded
      // upfront instead (see below), as the draw.io application does, so the
      // page never has to evaluate a script chosen at render time.
      mxStencilRegistry.allowEval = false
      // The codec copies the attributes and the children of the XML onto the
      // decoded object, under the name given by the diagram. These names would
      // reach the prototype chain instead of the object.
      const forbiddenFields = ['__proto__', 'constructor', 'prototype']
      const isExcluded = mxObjectCodec.prototype.isExcluded
      mxObjectCodec.prototype.isExcluded = function (obj, attr, ...args) {
        return forbiddenFields.includes(attr) || isExcluded.call(this, obj, attr, ...args)
      }
      // The codec resolves the id of every element in maps that it creates as
      // arrays (objects, duplicates) or as a plain object (elements). With such
      // a map, the id "__proto__" resolves to Array.prototype or
      // Object.prototype, which the codec takes for an object decoded earlier,
      // and the attributes and the children of the element are then written on
      // that prototype. Whatever the codec assigns to these fields is replaced
      // by a map without a prototype, where an id only finds what the codec
      // stored under it.
      for (const name of ['objects', 'duplicates', 'elements']) {
        const map = Symbol(name)
        Object.defineProperty(mxCodec.prototype, name, {
          get() {
            return this[map]
          },
          set(value) {
            this[map] = value == null ? value : Object.assign(Object.create(null), value)
          }
        })
      }
    })
    await page.addScriptTag({ url: new URL('js/shapes-14-6-5.min.js', this.pageUrl).href })
  }

  /**
   * @returns {Promise<Browser>}
   * @private
   */
  async _connect() {
    const browserWSEndpoint = await getBrowserWSEndpoint()
    return await puppeteer.connect({
      browserWSEndpoint,
      ignoreHTTPSErrors: true,
      // Bound CDP calls made outside any convert race (see browser-instance.js).
      protocolTimeout
    })
  }
}

/**
 *
 * @param {Page} page
 * @param {string} svg
 * @returns {Promise<Buffer>}
 */
async function toPNG(page, svg) {
  await page.setContent(`<!DOCTYPE html>  
<html>
<head>  
<meta name="viewport" content="initial-scale=1.0, user-scalable=no" />  
<meta http-equiv="Content-Type" content="text/html; charset=utf-8" />  
</head>  
<body> 
${svg}
</body>
</html>`)
  const container = await page.$('svg')
  return Buffer.from(
    await container.screenshot({
      type: 'png',
      omitBackground: true
    })
  )
}

/**
 * @param {Browser} browser
 * @returns {Promise<Page>}
 */
async function newPage(browser) {
  return await browser.newPage()
}
