import { describe, it } from 'node:test'
import { deepEqual } from 'node:assert'
import { createBrowserInstance } from '../index.js'

const logger = { warn() {}, info() {}, error() {}, debug() {} }

/**
 * Applies the network policy to a fake page, then tells whether the page would be allowed to request each URL.
 */
async function decide({ pageUrl, safeMode }, urls) {
  const { applyNetworkPolicy } = createBrowserInstance({
    puppeteer: {},
    logger,
    envPrefix: 'KROKI_TEST'
  })
  let onRequest
  const page = {
    async setRequestInterception() {},
    on(event, listener) {
      if (event === 'request') {
        onRequest = listener
      }
    }
  }
  await applyNetworkPolicy(page, { pageUrl, safeMode })
  return urls.map(url => {
    if (onRequest === undefined) {
      return 'continue'
    }
    let decision
    onRequest({
      url: () => url,
      continue: () => {
        decision = 'continue'
      },
      abort: () => {
        decision = 'abort'
      }
    })
    return decision
  })
}

describe('#applyNetworkPolicy', () => {
  const pageUrl = 'file:///usr/local/kroki/assets/index.html'

  it('should allow the files next to a page served from file://', async () => {
    deepEqual(
      await decide({ pageUrl }, [
        pageUrl,
        'file:///usr/local/kroki/assets/js/app.min.js',
        'file:///usr/local/kroki/assets/stencils/basic.xml',
        'file:///usr/local/kroki/assets/js/../stencils/basic.xml'
      ]),
      ['continue', 'continue', 'continue', 'continue']
    )
  })

  it('should block the files outside the directory of a page served from file://', async () => {
    deepEqual(
      await decide({ pageUrl }, [
        'file:///etc/passwd',
        'file:///usr/local/kroki/package.json',
        'file:///usr/local/kroki/assets/../package.json',
        'file:///usr/local/kroki/assets/%2e%2e/package.json',
        'file:///usr/local/kroki/assets%2F..%2Fpackage.json',
        'file:///usr/local/kroki/assets-other/index.html',
        'file://remote-host/usr/local/kroki/assets/index.html'
      ]),
      ['abort', 'abort', 'abort', 'abort', 'abort', 'abort', 'abort']
    )
  })

  it('should block every file when the page is served over HTTP', async () => {
    deepEqual(
      await decide({ pageUrl: 'http://127.0.0.1:8080/public/index.html' }, [
        'http://127.0.0.1:8080/public/index.bundle.js',
        'file:///etc/passwd',
        'file:///public/index.bundle.js'
      ]),
      ['continue', 'abort', 'abort']
    )
  })

  it('should keep data: URLs and block remote origins', async () => {
    deepEqual(
      await decide({ pageUrl }, ['data:image/png;base64,AAAA', 'https://example.org/image.png']),
      ['continue', 'abort']
    )
  })

  it('should not restrict anything in unsafe mode', async () => {
    deepEqual(
      await decide({ pageUrl, safeMode: 'unsafe' }, [
        'file:///etc/passwd',
        'https://example.org/image.png'
      ]),
      ['continue', 'continue']
    )
  })
})
