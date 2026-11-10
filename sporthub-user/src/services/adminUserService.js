import axiosClient from '@/config/axiosClient';

export const getAdminUsers = (keyword = '', page = 0, size = 10, filters = {}) => {
  return axiosClient.get('/admin/users', {
    params: {
      keyword: keyword || undefined,
      page,
      size,
      ...filters,
    },
  });
};

export const getAdminUserById = (id) => {
  return axiosClient.get(`/admin/users/${id}`);
};

export const createAdminUser = (data) => {
  return axiosClient.post('/admin/users', data);
};

export const updateAdminUser = (id, data) => {
  return axiosClient.put(`/admin/users/${id}`, data);
};

export const updateAdminUserStatus = (id, status) => {
  return axiosClient.put(`/admin/users/${id}/status`, {
    status,
  });
};

export const updateAdminUserRoles = (id, roles) => {
  return axiosClient.put(`/admin/users/${id}/roles`, {
    roles,
  });
};

export const deactivateAdminUser = (id) => {
  return axiosClient.delete(`/admin/users/${id}`);
};

export const updateAdminUserAvatar = (id, file) => {
  const formData = new FormData();

  formData.append('file', file);

  return axiosClient.put(
    `/admin/users/${id}/avatar`,
    formData,
    {
      headers: {
        'Content-Type': 'multipart/form-data',
      },
    }
  );
};
