import { ArrowLeft } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { openPlayApi } from '@/services/open-play';
import OpenPlayCard from '@/user/components/open-play-card';
export default function OpenPlayDetailPage() {
  const { id } = useParams();
  const [session, setSession] = useState(null),
    [error, setError] = useState(''),
    [revision, setRevision] = useState(0);
  useEffect(() => {
    const request = new AbortController();
    setSession(null);
    setError('');
    if (!/^[1-9][0-9]*$/.test(id ?? '')) {
      setError('Mã kèo không hợp lệ.');
      return () => request.abort();
    }
    openPlayApi
      .get(id, request.signal)
      .then((row) => {
        if (!request.signal.aborted) setSession(row);
      })
      .catch((failure) => {
        if (!request.signal.aborted)
          setError(
            failure.response?.status === 404
              ? 'Không tìm thấy kèo.'
              : 'Không tải được chi tiết kèo.',
          );
      });
    return () => request.abort();
  }, [id, revision]);
  return (
    <main className="op-detail-shell">
      <div className="op-detail-toolbar">
        <Link className="op-back-link" to="/open-play">
          <span className="op-back-icon" aria-hidden="true">
            <ArrowLeft size={16} />
          </span>
          <span>Tất cả kèo</span>
        </Link>
        <Button variant="outline" onClick={() => setRevision((n) => n + 1)}>
          Tải lại
        </Button>
      </div>
      {error ? (
        <p role="alert">{error}</p>
      ) : session ? (
        <OpenPlayCard key={id} session={session} onChanged={setSession} detail />
      ) : (
        <p role="status">Đang tải kèo…</p>
      )}
    </main>
  );
}
