#!/usr/bin/env node
const { run } = require('@softwaretechnik/dbml-renderer')

const encoding = 'utf-8'
let data

// Absolute http(s)/mailto URLs, or relative references (no scheme): the part before the first
// "/", "?" or "#" must not contain ":" (a scheme) or "&" (an XML entity that could hide one).
const SAFE_URL = /^(?:(?:https?|mailto):|[^:&/?#]*(?:[/?#]|$))/i

// The renderer copies the table "url" setting (and anything injected in the HTML-like label,
// e.g. through "headercolor") into Graphviz HREF attributes without validation.
// Remove the links whose scheme is not allowed (javascript:, data:...) to prevent XSS.
function removeUnsafeLinks(svg) {
  return svg.replace(/\s(?:xlink:)?href="([^"]*)"/g, (attribute, url) =>
    SAFE_URL.test(url) ? attribute : ''
  )
}

// When the parser accepts the diagram but its result is incomplete (an empty table, for instance),
// the renderer prints the validation error with console.debug (on stdout) and throws a bare "Zod Error".
// Keep the validation error to report what is wrong, and keep stdout for the SVG.
let validationError
console.debug = value => {
  validationError = value
}

// A validation error is a tree: one branch per kind of element (table, enum, ref...), each with its own issues.
// The branch of the actual kind of the element is the one that does not complain about the "type" of the element.
function findIssue(issue) {
  if (!Array.isArray(issue?.unionErrors)) {
    return issue
  }
  const branches = issue.unionErrors.map(unionError => unionError.issues ?? [])
  const branch =
    branches.find(issues => issues.every(it => it.path?.at(-1) !== 'type')) ?? branches[0] ?? []
  return findIssue(branch[0]) ?? issue
}

function describeValidationError(error) {
  const issue = findIssue(error?.issues?.[0])
  if (issue === undefined || !Array.isArray(issue.path) || typeof issue.message !== 'string') {
    return 'The diagram is not valid: an element is incomplete.'
  }
  const [index, ...path] = issue.path
  const element = typeof index === 'number' ? `the element number ${index + 1}` : 'an element'
  const detail = path.length > 0 ? `${path.join('.')}: ${issue.message}` : issue.message
  // "items" are the columns of a table, the values of an enum or the tables of a group
  const hint =
    path.at(-1) === 'items' && issue.received === 'null'
      ? ' A table, an enum or a group is probably empty.'
      : ''
  return `The diagram is not valid: ${element} is incomplete (${detail}).${hint}`
}

async function convert() {
  const source = data.toString(encoding)
  if (source === '') {
    return
  }
  try {
    const svg = removeUnsafeLinks(run(source, 'svg'))
    console.log(svg)
  } catch (err) {
    // only print the message of the error: the stack trace names files of the server and does not help to fix the diagram
    const message =
      err?.message === 'Zod Error' ? describeValidationError(validationError) : err?.message
    console.error(typeof message === 'string' && message !== '' ? message : String(err))
    process.exit(1)
  }
}

const [, , ...args] = process.argv
if (args[0] === '--version') {
  const version = require('./package.json').dependencies['@softwaretechnik/dbml-renderer']
  console.log(`dbml ${version}`)
  process.exit(0)
}

;(async () => {
  data = ''
  process.stdin.setEncoding(encoding)

  process.stdin.on('readable', () => {
    let chunk = process.stdin.read()
    while (chunk) {
      data += chunk
      chunk = process.stdin.read()
    }
  })

  process.stdin.on('end', async () => {
    // There will be a trailing \n from the user hitting enter. Get rid of it.
    data = data.replace(/\n$/, '')
    await convert()
  })
})()
