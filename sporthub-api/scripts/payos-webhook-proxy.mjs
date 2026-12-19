import http from 'node:http';

// Expose only this callback through the tunnel; verification stays in the backend.
const route = '/api/payments/payos/webhook';
const limit = 32 * 1024;
const server = http.createServer((req, res) => {
  if (req.method !== 'POST' || req.url !== route) {
    res.writeHead(404).end();
    return;
  }
  let size = 0;
  const chunks = [];
  req.on('data', chunk => {
    size += chunk.length;
    if (size > limit) {
      if (!res.headersSent) res.writeHead(413).end();
      chunks.length = 0;
    } else chunks.push(chunk);
  });
  req.on('end', () => {
    if (size > limit) return;
    const body = Buffer.concat(chunks);
    const upstream = http.request({
      hostname: '127.0.0.1', port: 8080, path: route, method: 'POST',
      headers: { 'content-type': 'application/json', 'content-length': body.length },
      timeout: 20_000,
    }, reply => {
      res.writeHead(reply.statusCode, { 'content-type': 'application/json' });
      reply.pipe(res);
      console.log(`${new Date().toISOString()} callback upstream=${reply.statusCode}`);
    });
    upstream.on('timeout', () => upstream.destroy(new Error('upstream timeout')));
    upstream.on('error', () => {
      if (!res.headersSent) res.writeHead(502);
      res.end();
    });
    req.on('aborted', () => upstream.destroy());
    res.on('close', () => { if (!res.writableFinished) upstream.destroy(); });
    upstream.end(body);
  });
});
server.requestTimeout = 30_000;
server.headersTimeout = 10_000;
server.listen(5119, '127.0.0.1', () => console.log('J2EE webhook-only proxy listening on 127.0.0.1:5119'));
