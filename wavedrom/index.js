#!/usr/bin/env node
const { convert: convertWaveDrom } = require('./convert.js')

const encoding = 'utf-8'
let data

function convert() {
  const source = data.toString(encoding)
  try {
    const result = convertWaveDrom(source)
    console.log(result)
  } catch (err) {
    fail(err)
  }
}

// Report the error as a JSON object on stderr, with its location in the diagram source when JSON5 gives it.
// The server returns the message and the location to the client as is (see CommandStatusHandler).
function fail(err) {
  const error = {
    message: typeof err?.message === 'string' && err.message !== '' ? err.message : String(err)
  }
  // JSON5 syntax error: the line and the column start at 1
  if (Number.isInteger(err?.lineNumber) && Number.isInteger(err?.columnNumber)) {
    error.line = err.lineNumber
    error.column = err.columnNumber
  }
  console.error(JSON.stringify({ error }))
  process.exit(1)
}

const [, , ...args] = process.argv
if (args[0] === '--version') {
  const version = require('./package.json').dependencies.wavedrom
  console.log(`wavedrom ${version}`)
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
    let chunk = process.stdin.read()
    while (chunk) {
      data += chunk
      chunk = process.stdin.read()
    }
  })

  process.stdin.on('end', () => {
    // There will be a trailing \n from the user hitting enter. Get rid of it.
    data = data.replace(/\n$/, '')
    convert()
  })
}
