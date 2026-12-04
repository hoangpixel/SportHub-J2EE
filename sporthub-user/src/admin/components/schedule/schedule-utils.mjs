export const slotRate = (hourlyRate, duration) =>
  hourlyRate == null ? '' : ((Number(hourlyRate) * duration) / 60).toFixed(2);

export function setScheduleDaysActive(schedule, isActive) {
  return schedule.map((day) => ({ ...day, isActive }));
}

export function generationError(schedule, dirty, dayOfWeek, duration) {
  if (dirty)
    return 'Lịch tuần có thay đổi chưa lưu. Hãy lưu lịch tuần thành công trước khi sinh giá.';
  if (!Number.isInteger(duration) || duration < 1 || duration > 1440)
    return 'Thời lượng phải là số nguyên từ 1 đến 1440 phút.';
  const minutes = (time) => Number(time.slice(0, 2)) * 60 + Number(time.slice(3, 5));
  const eligible = schedule.filter(
    (item) => item.isActive && (dayOfWeek === '' || item.dayOfWeek === Number(dayOfWeek)),
  );
  if (!eligible.length)
    return 'Chưa có lịch hoạt động đã lưu cho ngày áp dụng. Tích ngày hoạt động và bấm Lưu lịch tuần trước.';
  if (!eligible.some((item) => minutes(item.closeTime) - minutes(item.openTime) >= duration))
    return 'Lịch đã lưu không đủ thời gian cho một khung giờ. Giảm thời lượng hoặc mở rộng lịch trong giờ cơ sở rồi lưu lại.';
  return '';
}
