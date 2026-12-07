import axios, {
  type AxiosError,
  type AxiosInstance,
  type AxiosRequestConfig,
  type AxiosResponse,
} from 'axios'
import { API_BASE_URL } from '@/config'
import type { ApiEnvelope } from '@/types'
import { storage } from '@/utils/storage'
import { ApiError } from './errors'

interface RetryableConfig extends AxiosRequestConfig {
  _retry?: boolean
}

let refreshPromise: Promise<string> | null = null

async function refreshAccessToken(): Promise<string> {
  const refreshToken = storage.getRefreshToken()
  if (!refreshToken) throw new Error('NO_REFRESH_TOKEN')
  if (!refreshPromise) {
    refreshPromise = axios
      .post<ApiEnvelope<{ accessToken: string; refreshToken: string }>>(
        `${API_BASE_URL}/auth/refresh`,
        { refreshToken },
        { headers: { 'Content-Type': 'application/json' }, timeout: 15_000 },
      )
      .then((response) => {
        const data = response.data.data
        if (!data?.accessToken || !data?.refreshToken) {
          throw new Error('INVALID_REFRESH_RESPONSE')
        }
        storage.setToken(data.accessToken)
        storage.setRefreshToken(data.refreshToken)
        return data.accessToken
      })
      .finally(() => {
        refreshPromise = null
      })
  }
  return refreshPromise
}

const service: AxiosInstance = axios.create({
  baseURL: API_BASE_URL,
  timeout: 30_000,
  withCredentials: false,
  headers: {
    'Content-Type': 'application/json',
    Accept: 'application/json',
  },
})

service.interceptors.request.use((config) => {
  const token = storage.getToken()
  if (token) {
    config.headers.Authorization = token.startsWith('Bearer ') ? token : `Bearer ${token}`
  }
  const tenantId = storage.getTenantId()
  if (tenantId) {
    // 仅作为上下文提示；Spring Boot 必须从 JWT 重新解析 tenant_id 并校验成员关系。
    config.headers['X-Tenant-Id'] = tenantId
  }
  config.headers['X-Request-Id'] = crypto.randomUUID?.() || `${Date.now()}`
  return config
})

function isEnvelope(value: unknown): value is ApiEnvelope<unknown> {
  return (
    typeof value === 'object' &&
    value !== null &&
    'code' in value &&
    'data' in value
  )
}

service.interceptors.response.use(
  (response: AxiosResponse) => {
    const payload = response.data
    if (isEnvelope(payload)) {
      if (payload.code === 0 || payload.code === 200) {
        return payload.data as never
      }
      throw new ApiError(payload.message || '请求失败', payload.code, response.status)
    }
    return payload as never
  },
  async (error: AxiosError<{ code?: number; message?: string; msg?: string }>) => {
    if (error.code === 'ERR_CANCELED') {
      return Promise.reject(new DOMException('Aborted', 'AbortError'))
    }
    const status = error.response?.status
    const body = error.response?.data
    const config = error.config as RetryableConfig | undefined
    const isAuthRequest = Boolean(
      config?.url && /\/auth\/(login|register|refresh)/.test(config.url),
    )
    const canRefresh = status === 401
      && !isAuthRequest
      && !config?._retry
      && Boolean(config)
      && Boolean(storage.getRefreshToken())

    if (canRefresh && config) {
      config._retry = true
      try {
        const accessToken = await refreshAccessToken()
        config.headers = {
          ...config.headers,
          Authorization: `Bearer ${accessToken}`,
          'X-Tenant-Id': storage.getTenantId(),
        }
        return service.request(config)
      } catch {
        storage.clearAuth()
        window.dispatchEvent(new CustomEvent('knowflow:unauthorized'))
        return Promise.reject(new ApiError('登录状态已失效，请重新登录', 401, 401))
      }
    }

    const message =
      body?.message ||
      body?.msg ||
      (status === 401
        ? '登录状态已失效，请重新登录'
        : status === 403
          ? '当前账号无权执行此操作'
          : status === 404
            ? '请求的资源不存在'
            : status === 429
              ? '操作过于频繁，请稍后重试'
              : status && status >= 500
                ? '服务暂时不可用，请稍后重试'
                : error.code === 'ECONNABORTED'
                  ? '请求超时，请检查网络或稍后重试'
                  : '网络连接异常，请确认后端服务已启动')

    if (status === 401) {
      storage.clearAuth()
      window.dispatchEvent(new CustomEvent('knowflow:unauthorized'))
    }
    return Promise.reject(new ApiError(message, body?.code ?? status ?? 0, status, body))
  },
)

async function request<T>(config: AxiosRequestConfig): Promise<T> {
  // The response interceptor already unwraps the {code,message,data} envelope.
  return (await service.request<T>(config)) as unknown as T
}

export const http = {
  get<T>(url: string, params?: Record<string, unknown>, config?: AxiosRequestConfig): Promise<T> {
    return request<T>({ ...config, url, method: 'GET', params })
  },
  post<T>(url: string, data?: unknown, config?: AxiosRequestConfig): Promise<T> {
    return request<T>({ ...config, url, method: 'POST', data })
  },
  put<T>(url: string, data?: unknown, config?: AxiosRequestConfig): Promise<T> {
    return request<T>({ ...config, url, method: 'PUT', data })
  },
  patch<T>(url: string, data?: unknown, config?: AxiosRequestConfig): Promise<T> {
    return request<T>({ ...config, url, method: 'PATCH', data })
  },
  delete<T>(url: string, config?: AxiosRequestConfig): Promise<T> {
    return request<T>({ ...config, url, method: 'DELETE' })
  },
  upload<T>(
    url: string,
    formData: FormData,
    onProgress?: (percent: number) => void,
  ): Promise<T> {
    return request<T>({
      url,
      method: 'POST',
      data: formData,
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 120_000,
      onUploadProgress: (event) => {
        if (!event.total) return
        onProgress?.(Math.round((event.loaded / event.total) * 100))
      },
    })
  },
}

export default service
