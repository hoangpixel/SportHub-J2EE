import axios from 'axios';
import axiosClient from '@/config/axiosClient';
const client = axios.create({ baseURL: axiosClient.defaults.baseURL, timeout: 20000 });
export const userPaymentApi = {
  mine: (page, token) =>
    client
      .get('/payments/my', {
        params: { page, size: 10 },
        headers: { Authorization: 'Bearer ' + token },
      })
      .then((r) => r.data),
};
