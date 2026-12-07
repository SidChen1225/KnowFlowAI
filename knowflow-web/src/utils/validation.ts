import type { FormItemRule } from 'element-plus'
import { ACCEPTED_FILE_EXTENSIONS, MAX_FILE_SIZE } from '@/constants'
import type { DocumentType } from '@/types'

export const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
export const PASSWORD_PATTERN = /^(?=.*[A-Za-z])(?=.*\d).{8,}$/

export const emailRules: FormItemRule[] = [
  { required: true, message: '请输入企业邮箱', trigger: 'blur' },
  { pattern: EMAIL_PATTERN, message: '请输入有效的邮箱地址', trigger: 'blur' },
]

export const passwordRules: FormItemRule[] = [
  { required: true, message: '请输入登录密码', trigger: 'blur' },
  { min: 8, message: '密码至少 8 位', trigger: 'blur' },
]

export const strongPasswordRules: FormItemRule[] = [
  { required: true, message: '请设置登录密码', trigger: 'blur' },
  {
    validator: (_rule, value: string, callback) => {
      if (!PASSWORD_PATTERN.test(value)) {
        callback(new Error('密码至少 8 位，且同时包含字母与数字'))
      } else {
        callback()
      }
    },
    trigger: 'blur',
  },
]

export function validateFile(file: File): string | null {
  const ext = `.${file.name.split('.').pop()?.toLowerCase() || ''}`
  if (!ACCEPTED_FILE_EXTENSIONS.includes(ext)) {
    return '仅支持 PDF、DOC、DOCX、TXT 格式'
  }
  if (file.size > MAX_FILE_SIZE) {
    return '单个文件不能超过 50MB'
  }
  if (file.size === 0) {
    return '文件内容为空，无法上传'
  }
  return null
}

export function detectDocumentType(fileName: string): DocumentType {
  const ext = fileName.split('.').pop()?.toUpperCase() || 'PDF'
  if (ext === 'DOC') return 'DOC'
  if (ext === 'DOCX') return 'DOCX'
  if (ext === 'TXT') return 'TXT'
  return 'PDF'
}

export function isEmail(value: string): boolean {
  return EMAIL_PATTERN.test(value)
}
