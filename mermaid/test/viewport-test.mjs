'use strict'

// must be declared first
import '../src/logger.js'

import { describe, it } from 'node:test'
import { deepEqual, rejects } from 'node:assert'
import { Worker } from '../src/worker.js'
import Task from '../src/task.js'

// Records the viewport set on the page, then stops the conversion before it needs a real browser.
function fakeBrowser (viewports) {
  return async () => ({
    newPage: async () => ({
      setViewport: async (viewport) => {
        viewports.push(viewport)
      },
      goto: async () => {
        throw new Error('Stop after setViewport')
      },
      close: async () => {}
    }),
    disconnect: async () => {}
  })
}

async function getViewport (worker) {
  const viewports = []
  worker._connect = fakeBrowser(viewports)
  await rejects(worker.convert(new Task('graph TD\nA-->B', false, 'unsafe')), /Stop after setViewport/)
  deepEqual(viewports.length, 1)
  return viewports[0]
}

describe('#viewport', function () {
  it('should set a page 800 pixels wide and 600 pixels high by default', async function () {
    deepEqual(await getViewport(new Worker()), { width: 800, height: 600 })
  })

  it('should use the width and height defined by the environment variables', async function () {
    process.env.KROKI_MERMAID_VIEWPORT_WIDTH = '1600'
    process.env.KROKI_MERMAID_VIEWPORT_HEIGHT = '1200'
    try {
      deepEqual(await getViewport(new Worker()), { width: 1600, height: 1200 })
    } finally {
      delete process.env.KROKI_MERMAID_VIEWPORT_WIDTH
      delete process.env.KROKI_MERMAID_VIEWPORT_HEIGHT
    }
  })
})
