import { api } from '../platform/module.js'

export function createTicket(submission) {
  return api('tickets', submission)
}

export function listTickets() {
  return api('tickets')
}
