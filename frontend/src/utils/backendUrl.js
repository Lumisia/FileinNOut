const trimTrailingSlash = (value) => String(value || '').replace(/\/+$/, '')

export const API_BASE_URL = trimTrailingSlash(
  globalThis.FILEINNOUT_API_BASE_URL || import.meta.env.VITE_API_BASE_URL || '/api',
)

export const apiPath = (path = '') => {
  if (!path) {
    return API_BASE_URL
  }

  const normalizedPath = path.startsWith('/') ? path : `/${path}`
  return `${API_BASE_URL}${normalizedPath}`
}
