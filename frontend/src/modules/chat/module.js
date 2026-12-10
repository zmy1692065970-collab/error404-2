import { api } from '../platform/module.js'

export function askQuestion(text, replyTo = null) {
  return api('questions', { text, replyTo })
}

export function readHistory() {
  return api('questions')
}

export function saveFeedback(id, value) {
  return api('questions/' + id + '/feedback', { value })
}
