// Diagrams that the diagram libraries reject, to check what the server answers.
//
// Used by the smoke tests, and by show-errors.js to print the answers of any server:
//
//   node ci/tests/show-errors.js                    # http://localhost:8000
//   node ci/tests/show-errors.js https://kroki.io
import fs from 'node:fs/promises'
import * as url from 'node:url'

const __dirname = url.fileURLToPath(new URL('.', import.meta.url))

// message: what the error message must contain
// line, column: the location of the error in the diagram source, when the server reports it
export const errorTests = [
  { engine: 'graphviz', file: 'graphviz.dot', message: /syntax error in line 3 near '->'/, line: 3 },
  { engine: 'blockdiag', file: 'blockdiag.diag', message: /got unexpected token: '->'/ },
  { engine: 'seqdiag', file: 'seqdiag.diag', message: /got unexpected token: '->'/ },
  { engine: 'actdiag', file: 'actdiag.diag', message: /got unexpected token: '->'/ },
  { engine: 'nwdiag', file: 'nwdiag.diag', message: /got unexpected token: '->'/ },
  { engine: 'packetdiag', file: 'packetdiag.diag', message: /got unexpected token: '-'/ },
  { engine: 'rackdiag', file: 'rackdiag.diag', message: /got unexpected token: '-'/ },
  { engine: 'plantuml', file: 'plantuml.puml', message: /Syntax Error\?/, line: 3 },
  { engine: 'c4plantuml', file: 'c4plantuml.puml', message: /./, line: 4 },
  { engine: 'dbml', file: 'dbml.dbml', message: /^Could not parse input at line 3:7\./ },
  { engine: 'dbml', file: 'dbml-empty-table.dbml', message: /the element number 2 is incomplete.* A table, an enum or a group is probably empty\./ },
  { engine: 'erd', file: 'erd.erd', message: /unexpected "-"/ },
  { engine: 'mermaid', file: 'mermaid.mmd', message: /Parse error on line 3/, line: 3 },
  { engine: 'bpmn', file: 'bpmn.bpmn', message: /Syntax error in graph/ },
  { engine: 'nomnoml', file: 'nomnoml.nomnoml', message: /^Parse error at line 2 column 20, expected "]" but got end of file$/, line: 2, column: 20 },
  { engine: 'vega', file: 'vega.vega', message: /is not valid JSON/ },
  { engine: 'vegalite', file: 'vegalite.vlite', message: /JSON/ },
  { engine: 'wavedrom', file: 'wavedrom.json5', message: /^JSON5: invalid end of input at 3:1$/, line: 3, column: 1 },
  { engine: 'bytefield', file: 'bytefield.bf', message: /resolve symbol: draw-foo/ },
  // a function called without a receiver must not get the global object as `this` (GHSA-7675-xc8p-w6v2)
  { engine: 'bytefield', file: 'bytefield-global-object.bf', message: /Cannot read properties of null \(reading 'process'\)/ },
  { engine: 'bytefield', file: 'bytefield-global-object-method.bf', message: /Cannot read properties of null \(reading 'process'\)/ },
  { engine: 'umlet', file: 'umlet.xml', message: /^Content is not allowed in prolog\./ },
  { engine: 'excalidraw', file: 'excalidraw.excalidraw', message: /is not valid JSON/ },
  { engine: 'pikchr', file: 'pikchr.pikchr', message: /^syntax error$/, line: 3, column: 13 },
  { engine: 'structurizr', file: 'structurizr.structurizr', message: /Unexpected tokens/, line: 4 },
  { engine: 'd2', file: 'd2.d2', message: /unknown shape "unknown"/ },
  { engine: 'wireviz', file: 'wireviz.yaml', message: /^Exception: X9 is not in connectors/ },
  { engine: 'tikz', file: 'tikz.tex', message: /Undefined control sequence/ },
  { engine: 'tikz', file: 'tikz-font-directory.tex', message: /Invalid DVI file: font with a directory/ },
  { engine: 'lini', file: 'lini.lini', message: /error:/ },
]

// A stack trace (Java, JavaScript, Python) or the noise of a logging library: it names files of the server
// and hides the message that tells how to fix the diagram.
export const NOISE_RX = /^\s+at .+(:\d+\)?|\))$|^Traceback \(most recent call last\)|^ {2}File ".*", line \d+|^SLF4J:/m

/**
 * @param {string} baseUrl - URL of the server, for instance http://localhost:8000
 * @param {{engine: string, file: string}} testCase
 * @param {string} [outputFormat]
 * @returns {Promise<{status: number, contentType: string|null, body: string, error: object|undefined}>}
 */
export async function requestError (baseUrl, testCase, outputFormat = 'svg') {
  const source = await fs.readFile(`${__dirname}/diagrams/errors/${testCase.file}`, 'utf8')
  const response = await fetch(`${baseUrl}/${testCase.engine}/${outputFormat}`, {
    method: 'POST',
    headers: { 'Content-Type': 'text/plain', Accept: 'application/json' },
    body: source,
    signal: AbortSignal.timeout(60_000)
  })
  const body = await response.text()
  let error
  try {
    error = JSON.parse(body).error
  } catch {
    // not a JSON response
  }
  return { status: response.status, contentType: response.headers.get('content-type'), body, error }
}
