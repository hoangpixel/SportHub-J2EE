import { PageHeader } from '@/components/shared';
import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogDescription,
} from '@/components/ui/dialog';
import { rankTierLabel } from '@/services/rank-appearance';
import {
  getAdminRanks,
  getAdminRank,
  RANK_TIERS,
  rankReadError,
} from '@/services/adminRankService';
import { getSports } from '@/services/sportService';

const emptyFilters = { keyword: '', sportId: '', tier: '' };
const selectClass = 'h-9 rounded-md border bg-background px-3 text-sm';
export default function AdminRanksPage() {
  const [draft, setDraft] = useState(emptyFilters);
  const [filters, setFilters] = useState(emptyFilters);
  const [page, setPage] = useState(0);
  const [reload, setReload] = useState(0);
  const [list, setList] = useState({ loading: true });
  const [sports, setSports] = useState({ items: [], page: -1, more: true, loading: false });
  const [selected, setSelected] = useState(null);
  const [detail, setDetail] = useState({});
  const listEpoch = useRef(0);
  const detailEpoch = useRef(0);
  const sportsEpoch = useRef(0);

  useEffect(() => {
    const epoch = ++listEpoch.current;
    setList({ loading: true });
    getAdminRanks({ ...filters, page, size: 20 })
      .then((data) => {
        if (epoch === listEpoch.current) setList({ data });
      })
      .catch((error) => {
        if (epoch === listEpoch.current) setList({ error: rankReadError(error) });
      });
    return () => {
      ++listEpoch.current;
    };
  }, [filters, page, reload]);

  async function loadSports(nextPage = 0) {
    const epoch = ++sportsEpoch.current;
    setSports((old) => ({ ...old, loading: true, error: '' }));
    try {
      const { data } = await getSports('', nextPage, 50);
      if (
        !data ||
        !Array.isArray(data.content) ||
        data.number !== nextPage ||
        typeof data.last !== 'boolean' ||
        data.content.some(
          (s) =>
            !(
              (Number.isSafeInteger(s.id) && s.id > 0) ||
              (typeof s.id === 'string' && /^[1-9][0-9]*$/.test(s.id))
            ) || typeof s.name !== 'string',
        )
      )
        throw new Error('INVALID_SPORT_PAGE');
      if (epoch === sportsEpoch.current)
        setSports((old) => ({
          items: nextPage === 0 ? data.content : [...old.items, ...data.content],
          page: nextPage,
          more: !data.last,
          loading: false,
        }));
    } catch {
      if (epoch === sportsEpoch.current)
        setSports((old) => ({
          ...old,
          loading: false,
          error: 'Không tải được bộ lọc môn thể thao.',
        }));
    }
  }
  useEffect(() => {
    loadSports();
    return () => {
      ++sportsEpoch.current;
    };
  }, []);
  useEffect(() => {
    const epoch = ++detailEpoch.current;
    if (!selected) {
      setDetail({});
      return;
    }
    setDetail({ loading: true });
    getAdminRank(selected)
      .then((data) => {
        if (epoch === detailEpoch.current) setDetail({ data });
      })
      .catch((error) => {
        if (epoch === detailEpoch.current) setDetail({ error: rankReadError(error) });
      });
    return () => {
      ++detailEpoch.current;
    };
  }, [selected, reload]);

  function apply(event) {
    event.preventDefault();
    setPage(0);
    setSelected(null);
    setFilters({ ...draft });
  }
  return (
    <div className="space-y-6">
      <PageHeader
        headingAs="h1"
        title="Quản lý Rank"
        description="Chỉ đọc Rank đã lưu. Quyền truy cập do máy chủ kiểm tra."
      />
      <Card>
        <CardHeader>
          <CardTitle>Rank người dùng</CardTitle>
        </CardHeader>
        <CardContent className="space-y-4">
          <form onSubmit={apply} className="flex flex-col gap-3 lg:flex-row lg:items-end">
            <label className="flex flex-1 flex-col gap-1 text-sm">
              Tìm tài khoản
              <Input
                value={draft.keyword}
                maxLength={100}
                placeholder="Tiền tố username hoặc email"
                onChange={(e) => setDraft({ ...draft, keyword: e.target.value })}
              />
            </label>
            <label className="flex flex-col gap-1 text-sm">
              Môn thể thao
              <select
                className={selectClass}
                value={draft.sportId}
                onChange={(e) => setDraft({ ...draft, sportId: e.target.value })}
              >
                <option value="">Tất cả môn</option>
                {sports.items.map((s) => (
                  <option key={String(s.id)} value={String(s.id)}>
                    {s.name}
                  </option>
                ))}
              </select>
            </label>
            <label className="flex flex-col gap-1 text-sm">
              Bậc
              <select
                className={selectClass}
                value={draft.tier}
                onChange={(e) => setDraft({ ...draft, tier: e.target.value })}
              >
                <option value="">Tất cả bậc</option>
                {RANK_TIERS.map((t) => (
                  <option key={t} value={t}>
                    {rankTierLabel(t)}
                  </option>
                ))}
              </select>
            </label>
            <Button type="submit">Áp dụng</Button>
          </form>
          {sports.error && (
            <p role="alert" className="text-sm text-destructive">
              {sports.error}
            </p>
          )}
          {(sports.more || sports.error) && (
            <Button
              variant="ghost"
              disabled={sports.loading}
              onClick={() => loadSports(sports.page + 1)}
            >
              {sports.loading ? 'Đang tải môn…' : 'Tải thêm môn thể thao'}
            </Button>
          )}
          {list.loading && <p role="status">Đang tải Rank…</p>}
          {list.error && (
            <div>
              <p role="alert" className="text-destructive">
                {list.error}
              </p>
              <Button type="button" variant="outline" onClick={() => setReload((n) => n + 1)}>
                Thử lại
              </Button>
            </div>
          )}
          {list.data && (
            <>
              <p className="text-sm text-muted-foreground">
                {list.data.totalElements} Rank đã lưu. Tài khoản chưa có Rank không xuất hiện trong
                danh sách.
              </p>
              {!list.data.content.length ? (
                <p>Không có Rank phù hợp. Không tạo dữ liệu thay thế.</p>
              ) : (
                <div className="overflow-x-auto">
                  <table className="w-full text-left text-sm">
                    <caption className="sr-only">Danh sách Rank đã lưu</caption>
                    <thead>
                      <tr>
                        {['Tài khoản', 'Môn', 'Elo', 'Bậc', 'Thắng', 'Thua', 'Hòa', 'Thao tác'].map(
                          (h) => (
                            <th key={h} scope="col" className="whitespace-nowrap border-b p-3">
                              {h}
                            </th>
                          ),
                        )}
                      </tr>
                    </thead>
                    <tbody>
                      {list.data.content.map((r) => (
                        <tr key={r.id} className="border-b">
                          <td className="p-3">
                            <p className="font-medium">{r.fullName || r.username}</p>
                            <p>{r.username}</p>
                            <p className="text-xs text-muted-foreground">{r.email}</p>
                          </td>
                          <td className="p-3">{r.sportName}</td>
                          <td className="p-3">{r.ratingPoints}</td>
                          <td className="p-3">{rankTierLabel(r.rankTier)}</td>
                          <td className="p-3">{r.wins}</td>
                          <td className="p-3">{r.losses}</td>
                          <td className="p-3">{r.draws}</td>
                          <td className="p-3">
                            <Button
                              variant="outline"
                              onClick={() => setSelected(r.id)}
                              aria-label={'Xem Rank của ' + r.username}
                            >
                              Chi tiết
                            </Button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
              {list.data.totalPages > 1 && (
                <nav
                  aria-label="Phân trang Rank"
                  className="flex flex-wrap items-center justify-end gap-3"
                >
                  <Button
                    variant="outline"
                    disabled={page === 0}
                    onClick={() => {
                      setSelected(null);
                      setPage((n) => n - 1);
                    }}
                  >
                    Trước
                  </Button>
                  <span>
                    Trang {page + 1} / {list.data.totalPages}
                  </span>
                  <Button
                    variant="outline"
                    disabled={page + 1 >= list.data.totalPages || page >= 10000}
                    onClick={() => {
                      setSelected(null);
                      setPage((n) => n + 1);
                    }}
                  >
                    Sau
                  </Button>
                </nav>
              )}
            </>
          )}
        </CardContent>
      </Card>
      <Dialog
        open={selected !== null}
        onOpenChange={(open) => {
          if (!open) setSelected(null);
        }}
      >
        <DialogContent className="sm:max-w-xl">
          <DialogHeader>
            <DialogTitle>Chi tiết Rank</DialogTitle>
            <DialogDescription>
              Thông tin Rank đã lưu; không hỗ trợ chỉnh Elo hoặc bậc.
            </DialogDescription>
          </DialogHeader>
          {detail.loading && <p role="status">Đang tải chi tiết…</p>}
          {detail.error && <p role="alert">{detail.error}</p>}
          {detail.data && (
            <>
              <dl className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                {[
                  ['Tài khoản', detail.data.username],
                  ['Họ tên', detail.data.fullName || 'Chưa có'],
                  ['Email', detail.data.email],
                  ['Môn thể thao', detail.data.sportName],
                  ['Elo', detail.data.ratingPoints],
                  ['Bậc', rankTierLabel(detail.data.rankTier)],
                  ['Trận xếp hạng', detail.data.rankedMatches],
                  [
                    'Thắng / Thua / Hòa',
                    detail.data.wins + ' / ' + detail.data.losses + ' / ' + detail.data.draws,
                  ],
                  ['Ngày tạo', detail.data.createdAt || 'Chưa có'],
                  ['Cập nhật', detail.data.updatedAt || 'Chưa có'],
                ].map(([label, value]) => (
                  <div key={label}>
                    <dt className="text-sm text-muted-foreground">{label}</dt>
                    <dd className="break-words font-medium">{value}</dd>
                  </div>
                ))}
              </dl>
              <p className="text-sm text-muted-foreground">
                Lịch sử Rank: chưa có nguồn đọc được xác minh. Không suy diễn lịch sử từ thống kê.
              </p>
            </>
          )}
          <Button variant="outline" onClick={() => setSelected(null)}>
            Đóng
          </Button>
        </DialogContent>
      </Dialog>
    </div>
  );
}
