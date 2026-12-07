import { USE_MOCK } from '@/config'
import type {
  DocumentFile,
  DocumentListQuery,
  PageResult,
  UploadDocumentPayload,
  UploadDocumentResult,
} from '@/types'
import { documentFromRaw, documentStatus, pageResult } from '../adapters'
import { knowledgeApi } from './knowledge'
import { http } from '../request'
import { mockApi } from '../mock'

async function listForKb(
  kbId: string,
  query: DocumentListQuery,
): Promise<PageResult<DocumentFile>> {
  return http
    .get<Record<string, unknown>>(`/knowledge-bases/${kbId}/documents`, {
      page: query.page || 1,
      size: query.pageSize || 10,
      keyword: query.keyword || undefined,
    })
    .then((raw) => pageResult(raw, documentFromRaw, query.page, query.pageSize))
}

export const documentApi = {
  async list(query: DocumentListQuery = {}): Promise<PageResult<DocumentFile>> {
    if (USE_MOCK) return mockApi.document.list(query)
    if (query.kbId && query.kbId !== 'ALL') {
      const result = await listForKb(query.kbId, query)
      return filterResult(result, query)
    }
    const kbs = await knowledgeApi.list({ pageSize: 100 })
    const results = await Promise.all(
      kbs.list.map((kb) => listForKb(kb.id, { ...query, pageSize: 200 })),
    )
    const merged = results.flatMap((item) => item.list)
    const filtered = filterResult(
      {
        list: merged,
        total: merged.length,
        page: 1,
        pageSize: query.pageSize || 200,
      },
      query,
    )
    return filtered
  },

  detail(id: string): Promise<DocumentFile> {
    if (USE_MOCK) return mockApi.document.detail(id)
    return http.get<Record<string, unknown>>(`/documents/${id}`).then(documentFromRaw)
  },

  upload(payload: UploadDocumentPayload): Promise<UploadDocumentResult> {
    if (USE_MOCK) {
      return mockApi.document.upload({
        kbId: payload.kbId,
        file: payload.file,
        simulateFailure: payload.simulateFailure,
        onProgress: payload.onProgress,
      })
    }
    const formData = new FormData()
    formData.append('file', payload.file)
    return http
      .upload<Record<string, unknown>>(
        `/knowledge-bases/${payload.kbId}/documents`,
        formData,
        payload.onProgress,
      )
      .then((raw) => ({
        document: documentFromRaw(raw),
        message: '文件已保存，正在异步解析与索引',
      }))
  },

  retry(id: string): Promise<DocumentFile> {
    if (USE_MOCK) return mockApi.document.retry(id)
    return http.post<Record<string, unknown>>(`/documents/${id}/retry`).then(documentFromRaw)
  },

  remove(id: string): Promise<void> {
    if (USE_MOCK) return mockApi.document.remove(id)
    return http.delete<void>(`/documents/${id}`)
  },

  status(id: string): Promise<Pick<DocumentFile, 'id' | 'stageStep' | 'stageState' | 'searchable' | 'chunks' | 'errorInfo'>> {
    if (USE_MOCK) {
      return mockApi.document.detail(id).then((doc) => ({
        id: doc.id,
        stageStep: doc.stageStep,
        stageState: doc.stageState,
        searchable: doc.searchable,
        chunks: doc.chunks,
        errorInfo: doc.errorInfo,
      }))
    }
    return http.get<Record<string, unknown>>(`/documents/${id}/status`).then(documentStatus)
  },
}

function filterResult(
  result: PageResult<DocumentFile>,
  query: DocumentListQuery,
): PageResult<DocumentFile> {
  let list = result.list
  if (query.stageState && query.stageState !== 'ALL') {
    list = list.filter((item) => item.stageState === query.stageState)
  }
  if (query.keyword?.trim()) {
    const keyword = query.keyword.trim().toLowerCase()
    list = list.filter((item) => item.name.toLowerCase().includes(keyword))
  }
  if (query.type && query.type !== 'ALL') {
    list = list.filter((item) => item.type === query.type)
  }
  return { ...result, list, total: list.length }
}
