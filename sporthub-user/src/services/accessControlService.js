import axiosClient from '@/config/axiosClient';

export const getRoles = () => {
  return axiosClient.get('/admin/access/roles');
};

export const getPermissions = () => {
  return axiosClient.get('/admin/access/permissions');
};

export const updateRolePermissions = (roleId, permissionCodes) => {
  return axiosClient.put(
    `/admin/access/roles/${roleId}/permissions`,
    {
      permissionCodes,
    }
  );
};