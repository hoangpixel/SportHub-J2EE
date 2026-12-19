import axiosClient from '@/config/axiosClient';

export const getSports = (keyword = '', page = 0, size = 10, signal, activeOnly = false) => {
  return axiosClient.get('/sports', {
    signal,
    params: {
      keyword: keyword || undefined,
      page,
      size,
      activeOnly: activeOnly || undefined,
    },
  });
};

export const getSportById = (id, signal) => {
  return axiosClient.get(`/sports/${id}`, { signal });
};

export const createSport = (data) => {
  return axiosClient.post('/admin/sports', data);
};

export const updateSport = (id, data) => {
  return axiosClient.put(`/admin/sports/${id}`, data);
};

export const updateSportIcon = (id, file) => {
  const formData = new FormData();
  formData.append('file', file);

  return axiosClient.put(`/admin/sports/${id}/icon`, formData, {
    headers: {
      'Content-Type': 'multipart/form-data',
    },
  });
};

export const deleteSport = (id) => {
  return axiosClient.delete(`/admin/sports/${id}`);
};
