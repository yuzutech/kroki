// Print what a server answers to the diagrams of ci/tests/diagrams/errors.
//
//   node ci/tests/show-errors.js [url] [engine...]
//
//   node ci/tests/show-errors.js                               # http://localhost:8000, every engine
//   node ci/tests/show-errors.js https://kroki.io graphviz d2
import { errorTests, requestError } from './errors.js'

const [, , baseUrl = 'http://localhost:8000', ...engines] = process.argv
const testCases = engines.length > 0 ? errorTests.filter(testCase => engines.includes(testCase.engine)) : errorTests

for (const testCase of testCases) {
  let result
  try {
    result = await requestError(baseUrl.replace(/\/$/, ''), testCase)
  } catch (err) {
    console.log(`\n## ${testCase.engine} (${testCase.file})\nrequest failed: ${err.message}`)
    continue
  }
  const { status, error, body, contentType } = result
  const location = error?.line === undefined ? '' : `, line ${error.line}${error.column === undefined ? '' : `, column ${error.column}`}`
  console.log(`\n## ${testCase.engine} (${testCase.file})\n${status}${error?.type ? ` ${error.type}` : ''}${location}`)
  const message = error?.message ?? `(${contentType}) ${body}`
  const max = 1500
  console.log(message.length > max ? `${message.slice(0, max)}\n[... ${message.length - max} more characters]` : message)
}
