export const operationalStatuses = [
  ['AVAILABLE', 'Hoạt động'],
  ['UNAVAILABLE', 'Tạm ngưng hoạt động'],
  ['MAINTENANCE', 'Bảo trì'],
];

export function filterVenueStaff(people, keyword, status) {
  const search = keyword.trim().toLocaleLowerCase('vi');
  return people.filter(
    (person) =>
      `${person.username} ${person.fullName || ''}`.toLocaleLowerCase('vi').includes(search) &&
      (!status || String(person.isActive) === status),
  );
}

export function canChangeOperationalStatus(court, permitted) {
  return Boolean(
    permitted &&
      operationalStatuses.some(([status]) => status === court.configuredStatus) &&
      court.status !== 'INACTIVE',
  );
}

export function operationsError(error) {
  const status = error.response?.status;
  if (status === 401) return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.';
  if (status === 403)
    return 'Bạn chưa có quyền thực hiện thao tác này tại cơ sở. Cần quyền phù hợp và quyền sở hữu/phân công; đổi trạng thái sân cần OPERATE_COURTS.';
  if (status === 404)
    return 'Không tìm thấy cơ sở, nhân viên hoặc sân. Nếu API mới chưa được nạp, hãy khởi động lại backend J2EE.';
  return error.response?.data?.message || 'Không thể tải dữ liệu từ API. Vui lòng thử lại.';
}
