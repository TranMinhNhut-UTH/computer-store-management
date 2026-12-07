import { createApiTransport, ApiError } from './client.js'
export function createDirectoryClient(fetchRequest = globalThis.fetch.bind(globalThis)) {
  const request = createApiTransport(fetchRequest)
  return { async read(options = {}) {
    const [roles, catalog] = await Promise.all([request('/api/v1/roles', options), request('/api/v1/permissions', options)])
    if (!Array.isArray(roles) || roles.some(r => typeof r.code !== 'string' || typeof r.name !== 'string' || !Array.isArray(r.permissions))
      || !Array.isArray(catalog?.items) || catalog.items.some(p => typeof p.code !== 'string' || !['APPROVED', 'DENIED'].includes(p.policyStatus) || typeof p.registered !== 'boolean' || !Array.isArray(p.grantedRoles))) throw new ApiError(502)
    return { roles, items: catalog.items, uncataloguedCodes: catalog.uncataloguedCodes ?? [] }
  } }
}
export const directoryClient = createDirectoryClient()
