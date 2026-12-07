import { del, get, post, put } from './http'
import type { Reminder, ReminderPayload } from '@/types'

/** GET /reminders */
export function getReminders(): Promise<Reminder[]> {
  return get<Reminder[]>('/reminders')
}

/** POST /reminders */
export function createReminder(payload: ReminderPayload): Promise<Reminder> {
  return post<Reminder>('/reminders', payload)
}

/** PUT /reminders/{id} */
export function updateReminder(id: number, payload: ReminderPayload): Promise<Reminder> {
  return put<Reminder>(`/reminders/${id}`, payload)
}

/** DELETE /reminders/{id} */
export function deleteReminder(id: number): Promise<void> {
  return del<void>(`/reminders/${id}`)
}
