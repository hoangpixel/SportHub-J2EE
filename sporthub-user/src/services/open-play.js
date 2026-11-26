import api from '@/config/axiosClient';

export const openPlayLevels = {
  ANY: 'Mọi trình độ', BEGINNER: 'Mới bắt đầu', INTERMEDIATE: 'Trung bình', ADVANCED: 'Khá',
};

export const openPlayApi = {
  list: (signal) => api.get('/open-play', { signal }).then(({ data }) => data),
  publish: (request) => api.post('/open-play', request).then(({ data }) => data),
  join: (id) => api.post('/open-play/' + id + '/participants').then(({ data }) => data),
  leave: (id) => api.delete('/open-play/' + id + '/participants').then(({ data }) => data),
};

export function displayOpenPlayTime(session) {
  return session.startAt.slice(0, 10).split('-').reverse().join('/') + ' · ' +
    session.startAt.slice(11, 16) + '–' + session.endAt.slice(11, 16);
}
