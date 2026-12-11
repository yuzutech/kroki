export class InvalidOptionError extends Error {
  constructor(property, value) {
    super(
      `Invalid value for option ${property}: ${value}. A list must be written as [a,b,c] or as a JSON array of strings, numbers or booleans. An item that contains a comma, a parenthesis, a bracket or a quote must be sent in a JSON array, for instance ["rgb(143,188,143)","rgb(124,252,0)"].`
    )
    this.name = 'InvalidOptionError'
  }
}

export function updateConfig(initialConfig, config) {
  for (const property in Object.fromEntries(config)) {
    const propertyCamelCase = convertPropertyToCamelCase(property)
    if (
      propertyCamelCase === 'maxTextSize' ||
      propertyCamelCase === 'maxEdges' ||
      propertyCamelCase === 'securityLevel' ||
      propertyCamelCase === 'secure' ||
      propertyCamelCase === 'startOnLoad' ||
      propertyCamelCase === 'safeMode'
    ) {
      // Ignored for security reasons: these caps protect the service from
      // resource exhaustion. maxEdges/maxTextSize could later be opened up
      // behind a "safe mode" toggle.
      continue
    }
    const value = getTypedValue(property, config.get(property))
    set(initialConfig, propertyCamelCase, value)
  }
}

function convertPropertyToCamelCase(property) {
  const propertySplit = property.split('_')
  for (let i = 0; i < propertySplit.length; i++) {
    const split = propertySplit[i]
    const subSplit = split.split('-')
    if (subSplit.length > 1) {
      for (let j = 1; j < subSplit.length; j++) {
        subSplit[j] = subSplit[j].charAt(0).toUpperCase() + subSplit[j].substring(1)
      }
      propertySplit[i] = subSplit.join('')
    }
  }
  return propertySplit.join('.')
}

// Minimal replacement for lodash/set: assigns `value` at the dot-separated
// `path` in `object`, creating intermediate objects as needed.
function set(object, path, value) {
  const keys = path.split('.')
  let current = object
  for (let i = 0; i < keys.length - 1; i++) {
    const key = keys[i]
    if (current[key] === null || typeof current[key] !== 'object') {
      current[key] = {}
    }
    current = current[key]
  }
  current[keys[keys.length - 1]] = value
  return object
}

function getTypedValue(property, value) {
  const lowerCaseValue = value.toLowerCase()
  if (lowerCaseValue === 'true' || lowerCaseValue === 'false') {
    return lowerCaseValue === 'true'
  }
  if (value.startsWith('[') && value.endsWith(']')) {
    return getListValue(property, value)
  }
  if (!Number.isNaN(Number(value))) {
    return Number(value)
  }
  return value
}

function getListValue(property, value) {
  let array
  try {
    // A JSON array, as sent for a list in the diagram_options of a JSON request
    array = JSON.parse(value)
  } catch {
    // Not JSON: a list such as [#8FBC8F,#7CFC00]
  }
  if (array !== undefined) {
    if (array.every(item => ['string', 'number', 'boolean'].includes(typeof item))) {
      return array
    }
    throw new InvalidOptionError(property, value)
  }
  // No attempt is made to guess where an item such as rgb(143,188,143) ends: anything that is not
  // a plain item is rejected, and the error tells the client to send a JSON array instead.
  return value
    .substring(1, value.length - 1)
    .split(',')
    .map(item => {
      const trimmedItem = item.trim()
      if (trimmedItem === '' || /[()[\]"']/.test(trimmedItem)) {
        throw new InvalidOptionError(property, value)
      }
      return getTypedValue(property, trimmedItem)
    })
}
