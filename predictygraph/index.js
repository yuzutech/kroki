#!/usr/bin/env node
import { readFileSync } from 'node:fs'
import { listThemes, render } from 'predictygraph'
import pkg from './package.json' with { type: 'json' }

const args = process.argv.slice(2)
if (args[0] === '--version') {
  console.log(`predictygraph ${pkg.dependencies.predictygraph}`)
  process.exit(0)
}

function fail(message) {
  console.error(message)
  process.exit(1)
}

// --theme=NAME and --dark-theme=NAME are one argument each, so a value is never read as a flag.
// Without --animate, animated diagrams render their first frame (a still image).
const opts = { t: 0 }
for (const arg of args) {
  if (arg === '--animate') {
    delete opts.t
    continue
  }
  const [, key, value] = arg.match(/^--(theme|dark-theme)=(.*)$/) || []
  if (!key) fail(`unknown argument: ${arg}`)
  if (!listThemes().includes(value)) {
    fail(`unknown theme: ${value} (available: ${listThemes().join(', ')})`)
  }
  opts[key === 'theme' ? 'theme' : 'darkTheme'] = value
}

try {
  console.log(render(readFileSync(0, 'utf-8'), opts))
} catch (err) {
  fail(err.message)
}
