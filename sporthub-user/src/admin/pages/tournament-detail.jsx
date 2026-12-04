import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { PageHeader } from '@/components/shared';
import TournamentManagementDetail from '@/admin/components/TournamentManagementDetail';
import { getTournament, tournamentError } from '@/services/tournamentManagementService';

const statusNames = {
  UPCOMING: 'Sắp diễn ra',
  ONGOING: 'Đang diễn ra',
  COMPLETED: 'Hoàn tất',
  CANCELLED: 'Đã hủy',
};

export default function TournamentDetailPage() {
  const { id } = useParams();
  const [row, setRow] = useState(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [revision, setRevision] = useState(0);
  useEffect(() => {
    let active = true;
    setRow(null);
    setError('');
    setLoading(true);
    const number = Number(id);
    if (!/^[1-9][0-9]*$/.test(id ?? '') || !Number.isSafeInteger(number)) {
      setError('Mã giải đấu không hợp lệ.');
      setLoading(false);
      return () => {
        active = false;
      };
    }
    getTournament(number)
      .then((value) => {
        if (active) setRow(value);
      })
      .catch((failure) => {
        if (active) setError(tournamentError(failure));
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [id, revision]);
  return (
    <div className="min-w-0 space-y-5">
      <PageHeader title={row?.name || 'Chi tiết giải đấu'}>
        <Link to="/admin/tournaments" className="text-sm font-medium text-primary underline">
          Danh sách giải đấu
        </Link>
      </PageHeader>
      {loading && <p role="status">Đang tải giải đấu…</p>}
      {error && <p role="alert">{error}</p>}
      {row && (
        <TournamentManagementDetail
          key={row.id}
          row={row}
          statusNames={statusNames}
          onBusyChange={setBusy}
        />
      )}
    </div>
  );
}
