/**
 * 极简 Markdown 渲染：仅支持标题、列表、加粗、引用、行内代码。
 * 所有文本先经过 HTML 转义，避免 Mock / SSE 内容引发 XSS。
 */

function escapeHtml(raw: string): string {
  return raw
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#039;')
}

function inline(raw: string): string {
  return raw
    .replace(/`([^`]+)`/g, '<code>$1</code>')
    .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
    .replace(/\[(\d+)\]/g, '<span class="citation-ref">[$1]</span>')
}

export function renderMarkdown(raw: string): string {
  const escaped = escapeHtml(raw || '')
  const lines = escaped.split('\n')
  const html: string[] = []
  let inList = false

  const closeList = () => {
    if (inList) {
      html.push('</ul>')
      inList = false
    }
  }

  for (const line of lines) {
    const trimmed = line.trim()
    if (!trimmed) {
      closeList()
      continue
    }
    if (/^###\s+/.test(trimmed)) {
      closeList()
      html.push(`<h4>${inline(trimmed.replace(/^###\s+/, ''))}</h4>`)
      continue
    }
    if (/^##\s+/.test(trimmed)) {
      closeList()
      html.push(`<h3>${inline(trimmed.replace(/^##\s+/, ''))}</h3>`)
      continue
    }
    if (/^(?:>|&gt;)\s?/.test(trimmed)) {
      closeList()
      html.push(`<blockquote>${inline(trimmed.replace(/^(?:>|&gt;)\s?/, ''))}</blockquote>`)
      continue
    }
    if (/^[-*]\s+/.test(trimmed)) {
      if (!inList) {
        html.push('<ul>')
        inList = true
      }
      html.push(`<li>${inline(trimmed.replace(/^[-*]\s+/, ''))}</li>`)
      continue
    }
    if (/^\d+[.、]\s*/.test(trimmed)) {
      if (!inList) {
        html.push('<ul class="ordered">')
        inList = true
      }
      html.push(`<li>${inline(trimmed.replace(/^\d+[.、]\s*/, ''))}</li>`)
      continue
    }
    closeList()
    html.push(`<p>${inline(trimmed)}</p>`)
  }
  closeList()
  return html.join('')
}
