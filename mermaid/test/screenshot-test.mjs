'use strict'

// must be declared first
import '../src/logger.js'

import { describe, it } from 'node:test'
import { deepEqual, rejects } from 'node:assert'
import { ScreenshotError, toPNG } from '../src/worker.js'

// The browser only fails to capture a screenshot under conditions that a test cannot reliably create
// (very large image, browser short on memory): use a fake page.
function fakePage ({ screenshot, boundingBox }) {
  return {
    setContent: async () => {},
    $: async () => ({ screenshot, boundingBox })
  }
}

const protocolError = new Error('Protocol error (Page.captureScreenshot): Unable to capture screenshot')

describe('#toPNG', function () {
  it('should name the likely cause and the size of the diagram when the browser is unable to capture a screenshot', async function () {
    const page = fakePage({
      screenshot: async () => { throw protocolError },
      boundingBox: async () => ({ x: 8, y: 8, width: 1200.4, height: 48000 })
    })
    await rejects(toPNG(page, '<svg id="container"></svg>'), (err) => {
      deepEqual(err instanceof ScreenshotError, true)
      deepEqual(err.name, 'ScreenshotError')
      deepEqual(err.message, 'Unable to capture a screenshot of the diagram (1201x48000 pixels). The diagram is probably too large to be converted to a PNG image: try to reduce its size, or use the SVG output format.')
      deepEqual(err.cause, protocolError)
      return true
    })
  })

  it('should leave out the size of the diagram when the browser does not report it', async function () {
    const page = fakePage({
      screenshot: async () => { throw protocolError },
      boundingBox: async () => { throw new Error('Target closed') }
    })
    await rejects(toPNG(page, '<svg id="container"></svg>'), (err) => {
      deepEqual(err.message, 'Unable to capture a screenshot of the diagram. The diagram is probably too large to be converted to a PNG image: try to reduce its size, or use the SVG output format.')
      return true
    })
  })

  it('should not blame the size of the diagram for another screenshot error', async function () {
    const targetClosed = new Error('Protocol error (Page.captureScreenshot): Target closed')
    const page = fakePage({
      screenshot: async () => { throw targetClosed },
      boundingBox: async () => null
    })
    await rejects(toPNG(page, '<svg id="container"></svg>'), targetClosed)
  })
})
