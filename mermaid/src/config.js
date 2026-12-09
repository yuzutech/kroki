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
    const value = getTypedValue(config.get(property))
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

function getTypedValue(value) {
  const lowerCaseValue = value.toLowerCase()
  if (lowerCaseValue === 'true' || lowerCaseValue === 'false') {
    return lowerCaseValue === 'true'
  }
  if (value.startsWith('[') && value.endsWith(']')) {
    // A JSON array, as sent for a list in the diagram_options of a JSON request
    try {
      const array = JSON.parse(value)
      if (Array.isArray(array)) {
        return array
      }
    } catch {
      // Not JSON: a list such as [#8FBC8F,#7CFC00]
    }
    const items = value.substring(1, value.length - 1)
    if (items.trim() === '') {
      return []
    }
    return items.split(',').map(item => getTypedValue(item.trim()))
  }
  if (!Number.isNaN(Number(value))) {
    return Number(value)
  }
  return value
}
