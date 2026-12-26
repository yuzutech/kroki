'use strict'

// must be declared first
import '../src/logger.js'

import { describe, it } from 'node:test'
import { deepEqual, rejects } from 'node:assert'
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

// Renders a diagram, then reads what it left on the prototypes of the export page.
class PrototypeStateWorker extends Worker {
  async _eval(page, task) {
    const svg = await super._eval(page, task)
    return await page.evaluate(svg => {
      const own = (prototype, name) => Object.hasOwn(prototype, name)
      return {
        rendered: svg.includes('<rect'),
        polluted: {
          array: ['x', 'width', 'marker', '0'].filter(name => own(Array.prototype, name)),
          object: ['x', 'width', 'marker', '0'].filter(name => own(Object.prototype, name))
        }
      }
    }, svg)
  }
}

const geometryWithId = (id, children = '') =>
  `<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/><mxCell id="2" value="Hello" vertex="1" parent="1"><mxGeometry id="${id}" x="10" y="10" width="80" height="30" marker="polluted" as="geometry">${children}</mxGeometry></mxCell></root></mxGraphModel>`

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

  for (const id of ['__proto__', 'constructor', 'prototype']) {
    it(`should not decode an element with the id ${id} into a prototype`, async () => {
      const state = await new PrototypeStateWorker().convert(new Task(geometryWithId(id)))
      deepEqual(state, { rendered: true, polluted: { array: [], object: [] } })
    })
  }

  it('should reject a child without a name in an element with the id __proto__', async () => {
    // decoded into Array.prototype, the element took such a child as an item of an array
    const child =
      '<mxCell as="" value="Child" vertex="1" parent="1"><mxGeometry x="100" y="100" width="40" height="20" as="geometry"/></mxCell>'
    await rejects(
      new Worker().convert(new Task(geometryWithId('__proto__', child))),
      /Could not add object mxCell/
    )
  })

  it('should still reject two elements that share an id', async () => {
    // the duplicate id check of the codec relies on the same maps
    const cell = y =>
      `<mxCell id="2" value="Hello" vertex="1" parent="1"><mxGeometry y="${y}" width="80" height="30" as="geometry"/></mxCell>`
    const xml = `<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>${cell(0)}${cell(40)}</root></mxGraphModel>`
    await rejects(new Worker().convert(new Task(xml)), /Duplicate ID '2'/)
  })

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
