/**
 * 全局运行配置。
 * Mock 与真实后端的切换只发生在 API 层，页面组件不感知具体实现。
 */
export const APP_NAME = import.meta.env.VITE_APP_TITLE || 'KnowFlow AI'
export const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080/api/v1'
export const USE_MOCK = import.meta.env.VITE_USE_MOCK !== 'false'
export const MOCK_DELAY = Number(import.meta.env.VITE_MOCK_DELAY || 420)
export const TOKEN_KEY = 'knowflow_access_token'
export const REFRESH_TOKEN_KEY = 'knowflow_refresh_token'
export const USER_KEY = 'knowflow_user'
export const TENANT_KEY = 'knowflow_tenant_id'
export const ROLE_KEY = 'knowflow_simulated_role'
export const APP_VERSION = '1.0.0'
