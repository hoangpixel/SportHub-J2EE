import { createServer } from 'node:http';
import { expect, it } from 'vitest';
import axiosClient from '@/config/axiosClient';
import { bookingRefundApi } from './bookingRefundService';

it('sends the refund bill as multipart bytes through the real Axios client', async () => {
  let received;
  const server = createServer(async (request, response) => {
    const chunks = [];
    for await (const chunk of request) chunks.push(chunk);
    received = {
      path: request.url,
      contentType: request.headers['content-type'],
      body: Buffer.concat(chunks).toString('utf8'),
    };
    response.writeHead(200, {
      'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*',
    });
    response.end(JSON.stringify({ status: 'REFUNDED', transactionCode: 'SH-RF-81' }));
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const originalBase = axiosClient.defaults.baseURL;
  axiosClient.defaults.baseURL = `http://127.0.0.1:${server.address().port}/api`;
  try {
    const form = new FormData();
    form.append('amount', '4500');
    form.append('transferredAt', '2026-12-07T22:44');
    form.append('bill', new Blob(['%PDF-1.7\nrefund-receipt'], { type: 'application/pdf' }), 'receipt.pdf');
    expect(await bookingRefundApi.confirm(81, form)).toEqual({
      status: 'REFUNDED', transactionCode: 'SH-RF-81',
    });
    expect(received.path).toBe('/api/admin/bookings/81/refund/confirm');
    expect(received.contentType).toMatch(/^multipart\/form-data; boundary=/);
    expect(received.body).toContain('name="amount"\r\n\r\n4500');
    expect(received.body).toContain('name="transferredAt"\r\n\r\n2026-12-07T22:44');
    expect(received.body).toContain('name="bill"; filename="receipt.pdf"');
    expect(received.body).toContain('%PDF-1.7\nrefund-receipt');
  } finally {
    axiosClient.defaults.baseURL = originalBase;
    await new Promise((resolve) => server.close(resolve));
  }
});
