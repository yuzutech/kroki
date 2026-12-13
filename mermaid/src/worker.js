import { fileURLToPath, URL } from 'node:url'
import path from 'node:path'
// eslint-disable-next-line
import puppeteer, { HTTPResponse, Page } from 'puppeteer'
import { logger } from './logger.js'
import { createSemaphore, QueueFullError } from '@kroki/browser-instance'
import { updateConfig } from './config.js'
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

export class MaxTextSizeError extends Error {
  constructor(actualSize, maxTextSize) {
    super(`Diagram source is too large: ${actualSize} characters (maximum is ${maxTextSize})`)
    this.name = 'MaxTextSizeError'
  }
}

export class ScreenshotError extends Error {
  /**
   * @param {Error} err - error thrown by the browser
   * @param {{width: number, height: number}|null} size - size of the diagram in pixels, when known
   */
  constructor(err, size) {
    // The browser does not say why it failed. On kroki.io, the diagrams that hit this error are
    // noticeably larger than the others, but it also happens when the browser is short on memory:
    // name the likely cause without stating it as a fact.
    const dimensions = size ? ` (${Math.ceil(size.width)}x${Math.ceil(size.height)} pixels)` : ''
    super(
      `Unable to capture a screenshot of the diagram${dimensions}. The diagram is probably too large to be converted to a PNG image: try to reduce its size, or use the SVG output format.`,
      { cause: err }
    )
    this.name = 'ScreenshotError'
  }
}

// Every page is laid out at the size of the viewport, and up to KROKI_MERMAID_MAX_CONCURRENCY
// pages are open at the same time.
const MAX_VIEWPORT_SIZE = 8192

/**
 * Reads the width or the height of the page from an environment variable.
 * The browser rejects a size that is not a positive integer, which would make every conversion
 * fail, so an invalid value is reported once at startup and the default is used instead.
 *
 * @param {string} name - name of the environment variable
 * @param {number} defaultValue - size in pixels when the variable is unset or invalid
 * @returns {number} size in pixels
 */
function readViewportSize(name, defaultValue) {
  const value = process.env[name]
  if (value === undefined || value.trim() === '') {
    return defaultValue
  }
  const size = Number(value)
  if (Number.isInteger(size) && size >= 1 && size <= MAX_VIEWPORT_SIZE) {
    return size
  }
  logger.warn(
    `Ignoring ${name}=${value}, the value must be an integer between 1 and ${MAX_VIEWPORT_SIZE}. Using ${defaultValue} instead.`
  )
  return defaultValue
}

// Re-exported for index.js, which maps it to a 503.
export { QueueFullError }

export class Worker {
  constructor() {
    this.pageUrl =
      process.env.KROKI_MERMAID_PAGE_URL ||
      `file://${path.join(__dirname, '..', 'assets', 'index.html')}`
    this.convertTimeout = process.env.KROKI_MERMAID_CONVERT_TIMEOUT || '10000'
    // A diagram that fits the page width (useMaxWidth) is scaled down to it, and a diagram that
    // reads the page width to lay itself out (gantt) is as wide as the page, in SVG as well as in PNG.
    this.viewport = {
      width: readViewportSize('KROKI_MERMAID_VIEWPORT_WIDTH', 800),
      height: readViewportSize('KROKI_MERMAID_VIEWPORT_HEIGHT', 600)
    }
    // KROKI_MERMAID_MAX_CONCURRENCY (6), KROKI_MERMAID_MAX_QUEUE_SIZE (100) and
    // KROKI_MERMAID_QUEUE_TIMEOUT (30s), see Semaphore in @kroki/browser-instance.
    this.semaphore = createSemaphore({ envPrefix: 'KROKI_MERMAID', maxConcurrency: 6 })
  }

  async convert(task, config) {
    const mermaidConfig = task.mermaidConfig
    // Reject oversized sources up front: mermaid would otherwise resolve with an
    // error *image* (HTTP 200) rather than failing. Done before spinning up a
    // page so a flood of huge payloads can't tie up the browser.
    const maxTextSize = mermaidConfig.maxTextSize
    if (maxTextSize && task.source.length > maxTextSize) {
      throw new MaxTextSizeError(task.source.length, maxTextSize)
    }
    await this.semaphore.acquire()
    try {
      return await this._convert(task, config)
    } finally {
      this.semaphore.release()
    }
  }

  async _convert(task, config) {
    const mermaidConfig = task.mermaidConfig
    // Connecting and opening the page happen inside the try block: they fail
    // when Chrome has just crashed or is wedged (e.g. newPage hitting the
    // protocol timeout). Doing them outside leaked the CDP connection on every
    // such failure.
    let browser
    let page
    try {
      browser = await this._connect()
      page = await newPage(browser)
      // Must run before the first navigation: mermaid.render() itself can
      // trigger a resource load (e.g. a flowchart image-shape node), not just
      // the later PNG screenshot step.
      await applyNetworkPolicy(page, { pageUrl: this.pageUrl, safeMode: task.safeMode })
      if (
        config !== null &&
        config !== undefined &&
        typeof config[Symbol.iterator] === 'function'
      ) {
        updateConfig(mermaidConfig, config)
      }
      await page.setViewport(this.viewport)
      await this._goto(page)
      const evalResult = await this._eval(page, task, mermaidConfig)
      if (evalResult?.error) {
        throw new SyntaxError(evalResult.error)
      }
      if (task.isPng) {
        return await toPNG(page, evalResult.svg)
      }
      return evalResult.svg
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
   * @param {{[key: string]: string|{}}} mermaidConfig
   * @returns {Promise<{svg: string|null, error: Error|null}>}
   * @private
   */
  async _eval(page, task, mermaidConfig) {
    return await Promise.race([
      page.evaluate(
        async (definition, mermaidConfig) => {
          window.mermaid.initialize(mermaidConfig)
          try {
            let { svg } = await window.mermaid.render('container', definition)
            // workaround: https://github.com/yuzutech/kroki/issues/1632
            // upstream issue: https://github.com/mermaid-js/mermaid/issues/1766
            // taken from: https://github.com/mermaid-js/mermaid-live-editor/blob/83382901cd7e15414b6f18b48b7dd9c4775f3a21/src/lib/components/Actions.svelte#L23-L26
            svg = svg
              .replaceAll('<br>', '<br/>')
              .replaceAll(/<img([^>]*)>/g, (_m, g) => `<img ${g} />`)
            return { svg, error: null }
          } catch (err) {
            return {
              svg: null,
              error: {
                name: 'name' in err && err.name,
                message: 'message' in err && err.message,
                stack: 'stack' in err && err.stack
              }
            }
          }
        },
        task.source,
        mermaidConfig
      ),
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
   * @returns {Promise<Browser>}
   * @private
   */
  async _connect() {
    const browserWSEndpoint = await getBrowserWSEndpoint()
    return await puppeteer.connect({
      browserWSEndpoint,
      ignoreHTTPSErrors: true,
      // Bound CDP calls made outside the convert race (see browser-instance.js).
      protocolTimeout
    })
  }
}

/**
 * @param {Browser} browser
 * @returns {Promise<Page>}
 */
async function newPage(browser) {
  return await browser.newPage()
}

/**
 *
 * @param {Page} page
 * @param {string} svg
 * @returns {Promise<Buffer>}
 */
export async function toPNG(page, svg) {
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
  const container = await page.$('#container')
  try {
    return Buffer.from(
      await container.screenshot({
        type: 'png',
        omitBackground: true
      })
    )
  } catch (err) {
    if (err?.message?.includes('Unable to capture screenshot')) {
      throw new ScreenshotError(err, await getSize(container))
    }
    throw err
  }
}

/**
 * @param {ElementHandle} element
 * @returns {Promise<{width: number, height: number}|null>} the size of the element, or null if the browser does not answer
 */
async function getSize(element) {
  try {
    const box = await element.boundingBox()
    return box ? { width: box.width, height: box.height } : null
  } catch (_err) {
    return null
  }
}
