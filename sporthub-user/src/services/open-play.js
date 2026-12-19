import api from '@/config/axiosClient';

export const openPlayLevels = {
  ANY: 'Mọi trình độ',
  BEGINNER: 'Mới bắt đầu',
  INTERMEDIATE: 'Trung bình',
  ADVANCED: 'Khá',
};

export const openPlayApi = {
  get: (id, signal) => api.get('/open-play/' + id, { signal }).then(({ data }) => data),
  myBookings: (signal) => api.get('/open-play/my-bookings', { signal }).then(({ data }) => data),
  list: (signal) => api.get('/open-play', { signal }).then(({ data }) => data),
  publish: (request) => api.post('/open-play', request).then(({ data }) => data),
  join: (id) => api.post('/open-play/' + id + '/participants').then(({ data }) => data),
  leave: (id) => api.delete('/open-play/' + id + '/participants').then(({ data }) => data),
};

export function displayOpenPlayTime(session) {
  return (
    session.startAt.slice(0, 10).split('-').reverse().join('/') +
    ' · ' +
    session.startAt.slice(11, 16) +
    '–' +
    session.endAt.slice(11, 16)
  );
}

export function openPlayAvailability(session, now = Date.now()) {
  const remaining = session.remainingSlots ?? Math.max(0, session.capacity - session.participants);
  const deadline = Date.parse(
    /(?:Z|[+-]\d\d:\d\d)$/.test(session.joinDeadline)
      ? session.joinDeadline
      : session.joinDeadline + '+07:00',
  );
  const cancelled = session.status === 'CANCELLED';
  const ended = session.effectiveStatus === 'ENDED' || session.status === 'ENDED';
  const moderated = Boolean(session.closedAt);
  const closed =
    !Number.isFinite(deadline) ||
    deadline <= now ||
    ['CLOSED', 'UNAVAILABLE', 'ENDED'].includes(session.status) ||
    moderated;
  return {
    remaining,
    canJoin: !cancelled && !closed && remaining > 0 && session.canJoin !== false,
    canLeave:
      !cancelled &&
      !ended &&
      !moderated &&
      Number.isFinite(deadline) &&
      deadline > now &&
      session.status !== 'CLOSED' &&
      session.canLeave !== false &&
      (session.status !== 'UNAVAILABLE' || session.canLeave === true),
    label: moderated
      ? 'Đã đóng'
      : ended
        ? 'Đã kết thúc'
        : cancelled
          ? 'Buổi chơi đã bị hủy'
          : closed
            ? 'Đã đóng tham gia'
            : remaining === 0
              ? 'Đã đủ'
              : `Còn ${remaining} chỗ`,
  };
}
export function openPlayFee(session) {
  return Number(session.feePerPersonVnd ?? 0) === 0
    ? 'Miễn phí tham gia'
    : `${Number(session.feePerPersonVnd).toLocaleString('vi-VN')} VND/người · Thu tại sân`;
}
