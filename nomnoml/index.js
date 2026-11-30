#!/usr/bin/env node
const nomnoml = require('nomnoml')

const encoding = 'utf-8'
let data

function convert() {
  const source = data.toString(encoding)
  if (source === '') {
    return
  }
  try {
    console.log(nomnoml.renderSvg(source))
  } catch (err) {
    fail(err)
  }
}

// Report the error as a JSON object on stderr, with its location in the diagram source when nomnoml gives it.
// The server returns the message and the location to the client as is (see CommandStatusHandler).
function fail(err) {
  const error = {
    message: typeof err?.message === 'string' && err.message !== '' ? err.message : String(err)
  }
  // ParseError: the line starts at 1 but the column starts at 0, the server expects both to start at 1.
  // Write the message again so that it gives the same column as the "column" field.
  if (
    Number.isInteger(err?.line) &&
    Number.isInteger(err?.column) &&
    typeof err.expected === 'string' &&
    typeof err.actual === 'string'
  ) {
    error.line = err.line
    error.column = err.column + 1
    error.message = `Parse error at line ${error.line} column ${error.column}, expected ${err.expected} but got ${err.actual}`
  }
  console.error(JSON.stringify({ error }))
  process.exit(1)
}

const [, , ...args] = process.argv
if (args[0] === '--version') {
  const version = require('./package.json').dependencies.nomnoml
  console.log(`nomnoml ${version}`)
  process.exit(0)
}

if (process.stdin.isTTY) {
  // Even though executed by name, the first argument is still "node",
  // the second the script name. The third is the string we want.
  data = Buffer.from(process.argv[2] || '', encoding)
  convert()
} else {
  // Accepting piped content. E.g.:
  // echo "pass in this string as input" | ./example-script
  data = ''
  process.stdin.setEncoding(encoding)

  process.stdin.on('readable', () => {
    let chunk
    while ((chunk = process.stdin.read()) !== null) {
      data += chunk
    }
  })

  process.stdin.on('end', () => {
    // There will be a trailing \n from the user hitting enter. Get rid of it.
    data = data.replace(/\n$/, '')
    convert()
  })
}
