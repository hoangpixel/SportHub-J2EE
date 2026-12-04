import { Link } from 'react-router-dom';
import ProfileSeasonHistory from '../components/profile-season-history';
import RankPanel from '../components/rank-panel';
import SeasonRankings from '../components/season-rankings';

import { Button } from '@/components/ui/button';
import { Trophy } from 'lucide-react';
import { useState, useRef } from 'react';
import { getAuthClaims } from '@/services/authz';
import { initializeMyRanks } from '@/services/rankInitializationService';
export default function RanksPage() {
  const [busy, setBusy] = useState(false),
    [notice, setNotice] = useState(''),
    [revision, setRevision] = useState(0);
  const lock = useRef(false);
  async function initialize() {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setNotice('');
    try {
      const result = await initializeMyRanks();
      setNotice(
        result.deferredSportIds.length
          ? `Một số môn chưa tiếp nhận Rank mới: ${result.deferredSportIds.join(', ')}. Khi mùa hợp lệ, bấm bổ sung lại; Rank/Elo cũ được giữ nguyên.`
          : 'Đã bổ sung Rank đủ điều kiện. Rank/Elo cũ được giữ nguyên.',
      );
      setRevision((n) => n + 1);
    } catch (e) {
      setNotice(
        e?.response?.status === 401 || e?.response?.status === 403
          ? 'Vui lòng kiểm tra đăng nhập và quyền tài khoản.'
          : 'Chưa xác nhận được kết quả bổ sung Rank. Hãy tải lại bảng Rank để kiểm tra; hệ thống không tự gửi lại.',
      );
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <div className="mx-auto w-full min-w-0 max-w-6xl space-y-7 px-4 py-8 sm:px-6 sm:py-10 lg:px-8">
      <header className="space-y-3">
        <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-widest text-muted-foreground">
          <Trophy aria-hidden="true" className="size-4" />
          Xếp hạng SportHub
        </div>
        <h1 className="text-2xl font-bold tracking-tight sm:text-3xl">Bảng xếp hạng theo mùa</h1>
        <p className="max-w-2xl text-sm leading-relaxed text-muted-foreground">
          Theo dõi phong độ hiện tại và thành tích các mùa đã chốt theo từng môn thể thao.
        </p>
      </header>
      {getAuthClaims().isAuthenticated && (
        <div className="space-y-2">
          <button
            className="rounded-lg border px-4 py-2 font-semibold"
            disabled={busy}
            onClick={initialize}
          >
            {busy ? 'Đang kiểm tra…' : 'Bổ sung Rank còn thiếu'}
          </button>
          <p className="text-sm text-muted-foreground">
            Tài khoản vẫn sử dụng được khi một môn chưa có mùa hợp lệ. Bổ sung Rank không tự cấp
            quyền thi đấu xếp hạng hoặc reset Elo.
          </p>
          {notice && <p role="status">{notice}</p>}
        </div>
      )}
      <RankPanel key={revision} variant="full" />
      <Link to="/match-history" className="inline-block font-semibold text-primary underline">
        Lịch sử thi đấu cá nhân
      </Link>
      <ProfileSeasonHistory showLeaderboardLink={false} />
    </div>
  );
}
