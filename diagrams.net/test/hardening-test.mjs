'use strict'

// must be declared first
import '../src/logger.js'

import { describe, it } from 'node:test'
import { deepEqual } from 'node:assert'
import { Worker } from '../src/worker.js'
import Task from '../src/task.js'

const diagram = style =>
  `<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/><mxCell id="2" value="Hello" style="${style}" vertex="1" parent="1"><mxGeometry x="0" y="0" width="120" height="60" as="geometry"/></mxCell></root></mxGraphModel>`

// Reads the state of the export page once the worker has prepared it, instead of rendering a diagram.
class PageStateWorker extends Worker {
  async _eval(page) {
    return await page.evaluate(() => {
      /* global mxStencilRegistry, mxObjectCodec */
      const codec = new mxObjectCodec({})
      return {
        allowEval: mxStencilRegistry.allowEval,
        excluded: ['__proto__', 'constructor', 'prototype', 'geometry'].map(name =>
          codec.isExcluded({}, name, null, false)
        )
      }
    })
  }
}

describe('#hardening of the export page', function () {
  for (const safeMode of ['secure', 'unsafe']) {
    it(`should not evaluate the scripts of a stencil library on demand (${safeMode})`, async () => {
      const state = await new PageStateWorker().convert(new Task('', false, safeMode))
      deepEqual(state.allowEval, false)
    })

    it(`should not decode a field that reaches the prototype chain (${safeMode})`, async () => {
      const state = await new PageStateWorker().convert(new Task('', false, safeMode))
      deepEqual(state.excluded, [true, true, true, false])
    })
  }

  it('should still render a shape defined by a script', async () => {
    const fallback = await new Worker().convert(new Task(diagram('shape=mxgraph.mockup.unknown;')))
    const button = await new Worker().convert(
      new Task(diagram('shape=mxgraph.mockup.buttons.button;buttonStyle=round;fillColor=#008cff;'))
    )
    deepEqual(button.includes('Hello'), true)
    // an unknown shape falls back to a plain rectangle, the button is drawn with a path
    deepEqual(fallback.includes('<path'), false)
    deepEqual(button.includes('<path'), true)
  })

  it('should still render a shape defined by an XML stencil', async () => {
    const result = await new Worker().convert(new Task(diagram('shape=mxgraph.flowchart.decision;')))
    deepEqual(result.includes('<path'), true)
  })
})
