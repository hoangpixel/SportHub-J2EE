import api from '@/config/axiosClient';
const options = { timeout: 20000 };
const resourceId = (resource) => {
  if (!/^[A-Z_]{1,30}$/.test(resource)) throw Error('INVALID_RESOURCE');
  return resource;
};
const jobId = (id) => {
  if (typeof id !== 'string' || !/^[1-9][0-9]*$/.test(id)) throw Error('INVALID_JOB');
  return id;
};
const base = (resource) => '/admin/batch/' + resourceId(resource);
export const batchService = {
  configuration: async (resource) =>
    (await api.get(base(resource) + '/configuration', options)).data,
  template: async (resource) =>
    (await api.get(base(resource) + '/template', { ...options, responseType: 'blob' })).data,
  preview: async (resource, file) =>
    (
      await api.post(base(resource) + '/preview', file, {
        ...options,
        headers: { 'Content-Type': 'text/csv' },
      })
    ).data,
  startImport: async (resource, request) =>
    (await api.post(base(resource) + '/import', request, options)).data,
  startExport: async (resource, request) =>
    (await api.post(base(resource) + '/export', request, options)).data,
  history: async (resource, page = 0) =>
    (
      await api.get('/admin/batch/jobs', {
        ...options,
        params: { resource: resourceId(resource), page },
      })
    ).data,
  job: async (id) => (await api.get('/admin/batch/jobs/' + jobId(id), options)).data,
  errors: async (id) => (await api.get('/admin/batch/jobs/' + jobId(id) + '/errors', options)).data,
  download: async (id) =>
    (
      await api.get('/admin/batch/jobs/' + jobId(id) + '/download', {
        ...options,
        responseType: 'blob',
      })
    ).data,
  catchUp: async (resource, action, id) => {
    if (
      !action.path?.startsWith(base(resource) + '/') ||
      !/^[a-z][a-z-]{0,40}$/.test(action.path.slice(base(resource).length + 1)) ||
      !/^[a-z][a-zA-Z0-9]{0,39}$/.test(action.targetKey) ||
      !/^[1-9][0-9]*$/.test(id)
    )
      throw Error('INVALID_ACTION');
    return (await api.post(action.path, { [action.targetKey]: id }, options)).data;
  },
};
export function batchError(e, kind = 'command') {
  const status = e?.response?.status;
  if (kind !== 'command' && ![400, 401, 403, 404, 410, 429].includes(status)) {
    if (kind === 'download')
      return status === 409
        ? 'File chưa sẵn sàng. Vui lòng thử tải lại sau.'
        : 'Chưa tải được file. Kết quả tác vụ vẫn được lưu; hãy thử tải lại, không cần xuất lại.';
    return kind === 'history'
      ? 'Chưa tải được lịch sử xử lý. Vui lòng thử lại.'
      : 'Chưa cập nhật được trạng thái tác vụ. Vui lòng thử lại.';
  }
  return (
    {
      400: 'File hoặc lựa chọn chưa hợp lệ. Kiểm tra đúng mẫu CSV.',
      401: 'Vui lòng đăng nhập lại.',
      403: 'Bạn không có quyền thực hiện thao tác này.',
      404: 'Chức năng Batch chưa được mở hoặc không tìm thấy tác vụ.',
      409: 'Lệnh đã tồn tại hoặc dữ liệu đã thay đổi. Xem lịch sử để đối chiếu, không tự gửi lại.',
      410: 'File đã hết hạn. Vui lòng tạo lần xuất mới.',
      429: 'Hệ thống đang đầy. Vui lòng chờ.',
      503: 'Batch chưa sẵn sàng hoặc kết quả chưa rõ. Xem lịch sử trước khi gửi lệnh mới.',
    }[e?.response?.status] ||
    'Chưa xác định kết quả. Không tự gửi lại lệnh; tải lịch sử để đối chiếu.'
  );
}
export function saveBatchBlob(blob, name) {
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = name;
  anchor.hidden = true;
  document.body.appendChild(anchor);
  try {
    anchor.click();
  } finally {
    anchor.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }
}
