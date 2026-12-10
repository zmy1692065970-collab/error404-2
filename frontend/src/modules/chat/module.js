import { api } from '../platform/module.js'

export function askQuestion(text) {
  return api('questions', { text })
}

export function readHistory() {
  return api('questions')
}
