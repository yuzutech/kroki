'use strict'
// must be declared first
import { logger } from '../src/logger.js'

import { describe, it } from 'node:test'
import { deepEqual, throws } from 'node:assert'
import { InvalidOptionError, updateConfig } from '../src/config.js'

describe('#updateConfig', function () {
  it('should update config but ignore sensitive option', function () {
    const config = {
      theme: 'default',
      class: {
        useMaxWidth: false
      },
      er: {
        useMaxWidth: false
      },
      flowchart: {
        useMaxWidth: false
      },
      gantt: {
        useMaxWidth: false
      },
      git: {
        useMaxWidth: false
      },
      journey: {
        useMaxWidth: false
      },
      sequence: {
        useMaxWidth: false
      },
      state: {
        useMaxWidth: false
      }
    }
    let urlSearchParams = new URLSearchParams()
    urlSearchParams.set('er_title-top-margin', '10')
    urlSearchParams.set('SECURITY-level', 'loose')
    updateConfig(config, urlSearchParams)
    deepEqual(config.er.titleTopMargin, 10)
    deepEqual(config.securityLevel, undefined)
  })

  it('should ignore attempts to raise resource caps (maxEdges, maxTextSize)', function () {
    const config = {}
    const urlSearchParams = new URLSearchParams()
    urlSearchParams.set('max-edges', '500000')
    urlSearchParams.set('max-text-size', '5000000')
    updateConfig(config, urlSearchParams)
    deepEqual(config.maxEdges, undefined)
    deepEqual(config.maxTextSize, undefined)
  })

  it('should convert boolean values regardless of their case', function () {
    const config = {}
    const urlSearchParams = new URLSearchParams()
    urlSearchParams.set('flowchart_html-labels', 'True')
    urlSearchParams.set('sequence_mirror-actors', 'FALSE')
    updateConfig(config, urlSearchParams)
    deepEqual(config.flowchart.htmlLabels, true)
    deepEqual(config.sequence.mirrorActors, false)
  })

  it('should convert list values', function () {
    const config = {}
    const urlSearchParams = new URLSearchParams()
    urlSearchParams.set('journey_actor-colours', '[#8FBC8F,#7CFC00]')
    updateConfig(config, urlSearchParams)
    deepEqual(config.journey.actorColours, ['#8FBC8F', '#7CFC00'])
  })

  it('should convert list values with spaces or no item', function () {
    const config = {}
    const urlSearchParams = new URLSearchParams()
    urlSearchParams.set('journey_actor-colours', '[#8FBC8F, #7CFC00]')
    urlSearchParams.set('journey_section-fills', '[]')
    updateConfig(config, urlSearchParams)
    deepEqual(config.journey.actorColours, ['#8FBC8F', '#7CFC00'])
    deepEqual(config.journey.sectionFills, [])
  })

  it('should convert list values sent as a JSON array', function () {
    const config = {}
    const urlSearchParams = new URLSearchParams()
    urlSearchParams.set('journey_actor-colours', JSON.stringify(['#8FBC8F', '#7CFC00']))
    updateConfig(config, urlSearchParams)
    deepEqual(config.journey.actorColours, ['#8FBC8F', '#7CFC00'])
  })

  it('should convert a JSON array whose items contain a comma', function () {
    const config = {}
    const urlSearchParams = new URLSearchParams()
    urlSearchParams.set('journey_actor-colours', '["rgb(143,188,143)", "rgb(124,252,0)"]')
    updateConfig(config, urlSearchParams)
    deepEqual(config.journey.actorColours, ['rgb(143,188,143)', 'rgb(124,252,0)'])
  })

  for (const value of [
    '[rgb(143,188,143),rgb(124,252,0)]',
    "['#8FBC8F','#7CFC00']",
    '[#8FBC8F,#7CFC00,]',
    '[#8FBC8F,,#7CFC00]',
    '[[#8FBC8F],[#7CFC00]]',
    '[null]',
    '[{"a":1}]',
    '[["#8FBC8F"]]'
  ]) {
    it(`should reject the list value ${value}`, function () {
      const urlSearchParams = new URLSearchParams()
      urlSearchParams.set('journey_actor-colours', value)
      throws(
        () => updateConfig({}, urlSearchParams),
        err =>
          err instanceof InvalidOptionError &&
          err.message.startsWith(`Invalid value for option journey_actor-colours: ${value}. `) &&
          err.message.includes('JSON array')
      )
    })
  }
})
