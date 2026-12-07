import { get, put } from './http'
import type { PageResult } from '@/types/common'
import type {
  AdminPatient,
  AdminPatientDetail,
  PatientQuery,
  PatientStatus,
  PatientStatusPayload,
} from '@/types/patient'

export function fetchPatients(params: PatientQuery): Promise<PageResult<AdminPatient>> {
  return get<PageResult<AdminPatient>>('/admin/patients', params)
}

export function fetchPatientDetail(id: number): Promise<AdminPatientDetail> {
  return get<AdminPatientDetail>(`/admin/patients/${id}`)
}

export function updatePatientStatus(id: number, status: PatientStatus): Promise<void> {
  const payload: PatientStatusPayload = { status }
  return put<void>(`/admin/patients/${id}/status`, payload)
}
