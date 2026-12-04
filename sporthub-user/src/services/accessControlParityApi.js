import * as java from './accessControlService';
const validId = (id) => Number.isSafeInteger(id) && id > 0;
export async function getRoles() {
  const response = await java.getRoles();
  if (
    !Array.isArray(response.data) ||
    response.data.some(
      (r) =>
        !validId(r.id) ||
        typeof r.name !== 'string' ||
        !Array.isArray(r.permissions) ||
        r.permissions.some((p) => typeof p !== 'string'),
    )
  )
    throw new Error('Dữ liệu phân quyền chưa hợp lệ; hãy tải lại danh mục.');
  return response;
}
export async function getPermissions() {
  const response = await java.getPermissions();
  if (
    !Array.isArray(response.data) ||
    response.data.some((p) => !validId(p.id) || typeof p.code !== 'string')
  )
    throw new Error('Dữ liệu phân quyền chưa hợp lệ; hãy tải lại danh mục.');
  return { ...response, data: response.data.map((p) => ({ ...p, name: p.code })) };
}

export async function getRoleById(id) {
  const response = await getRoles();
  const row = response.data.find((r) => r.id === id);
  if (!row) throw new Error('Dữ liệu phân quyền chưa hợp lệ; hãy tải lại danh mục.');
  return { ...response, data: row };
}
export async function updateRolePermissions(id, codes) {
  if (!validId(id) || !Array.isArray(codes) || codes.some((c) => typeof c !== 'string'))
    throw new Error('Dữ liệu phân quyền chưa hợp lệ; hãy tải lại danh mục.');
  return java.updateRolePermissions(id, codes);
}
