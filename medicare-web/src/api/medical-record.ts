import request from './index'
import type { Result, MedicalRecord, PageParams, PageResponse } from '../types'

export interface MedicalRecordListQuery extends PageParams {
  patientId?: number
  registrationId?: number
}

/** 病历分页列表（可按患者/挂号筛选）。 */
export function listMedicalRecords(params: MedicalRecordListQuery = {}) {
  return request.get<any, Result<PageResponse<MedicalRecord>>>('/medical-records', { params })
}

export function getMedicalRecord(id: number) {
  return request.get<any, Result<MedicalRecord>>(`/medical-records/${id}`)
}

export function createMedicalRecord(data: MedicalRecord) {
  return request.post<any, Result<MedicalRecord>>('/medical-records', data)
}

export function updateMedicalRecord(id: number, data: MedicalRecord) {
  return request.put<any, Result<MedicalRecord>>(`/medical-records/${id}`, data)
}

export function deleteMedicalRecord(id: number) {
  return request.delete<any, Result<void>>(`/medical-records/${id}`)
}
