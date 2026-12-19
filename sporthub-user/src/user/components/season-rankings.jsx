import { sortSportOptions } from '@/services/sport-options';
import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { rankTierLabel } from '@/services/rank-appearance';
import SweetNotice from '@/components/shared/sweet-notice';
import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import api from '@/config/axiosClient';

const load = (url, params, signal) => api.get(url, { params, signal }).then(({ data }) => data);

export default function SeasonRankings() {
  const [sports, setSports] = useState(null);
  const [sport, setSport] = useState('');
  const [seasons, setSeasons] = useState([]);
  const [selected, setSelected] = useState('');
  const [page, setPage] = useState(1);
  const [board, setBoard] = useState(null);
  const [historyMode, setHistoryMode] = useState(false);
  const [history, setHistory] = useState(null);
  const [error, setError] = useState('');

  useEffect(() => {
    const request = new AbortController();
    load('/sports', { size: 100 }, request.signal)
      .then(({ content }) => {
        setSports(content);
        setSport(content.length ? String(content[0].id) : '');
      })
      .catch(() => {
        if (!request.signal.aborted) setError('Không tải được danh sách môn thể thao.');
      });
    return () => request.abort();
  }, []);

  useEffect(() => {
    if (!sport) return;
    const request = new AbortController();
    async function loadSeasons() {
      let currentPage = 1;
      const items = [];
      while (!request.signal.aborted) {
        const response = await load(
          '/season-rankings/sports/' + sport + '/seasons',
          { page: currentPage, size: 100 },
          request.signal,
        );
        items.push(...response.items);
        if (!response.items.length || items.length >= response.total) {
          if (!request.signal.aborted) setSeasons(items);
          return;
        }
        currentPage++;
      }
    }
    loadSeasons().catch(() => {
      if (!request.signal.aborted) setError('Không tải được danh sách mùa.');
    });
    return () => request.abort();
  }, [sport]);

  useEffect(() => {
    if (!sport || historyMode) return;
    const request = new AbortController();
    const endpoint = selected
      ? '/season-rankings/seasons/' + selected + '/leaderboard'
      : '/season-rankings/sports/' + sport + '/current';
    load(endpoint, { page, size: 20 }, request.signal)
      .then((data) => {
        if (!request.signal.aborted) setBoard(data);
      })
      .catch(() => {
        if (!request.signal.aborted) setError('Không tải được bảng xếp hạng mùa.');
      });
    return () => request.abort();
  }, [sport, selected, page, historyMode]);

  useEffect(() => {
    if (!sport || !historyMode) return;
    const request = new AbortController();
    load('/season-rankings/me', { sportId: sport, page, size: 20 }, request.signal)
      .then((result) => {
        if (!request.signal.aborted) setHistory(result);
      })
      .catch(() => {
        if (!request.signal.aborted) setError('Không tải được thành tích theo mùa.');
      });
    return () => request.abort();
  }, [sport, page, historyMode]);

  function resetBoard() {
    setBoard(null);
    setHistory(null);
    setError('');
  }

  return (
    <section className="space-y-4 rounded-xl border border-border bg-card p-4 sm:p-6">
      <h2 className="text-lg font-semibold">Xếp hạng theo mùa</h2>
      <div className="flex flex-wrap gap-2">
        <Button
          aria-pressed={!historyMode}
          variant={historyMode ? 'outline' : 'default'}
          onClick={() => {
            if (historyMode) {
              resetBoard();
              setPage(1);
              setHistoryMode(false);
            }
          }}
        >
          Bảng xếp hạng
        </Button>
        <Button
          aria-pressed={historyMode}
          variant={historyMode ? 'default' : 'outline'}
          onClick={() => {
            if (!historyMode) {
              resetBoard();
              setPage(1);
              setHistoryMode(true);
            }
          }}
        >
          Thành tích của tôi
        </Button>
      </div>
      <div className="flex flex-wrap gap-4">
        <label>
          {"Môn thể thao "}
          <NativeSearchableSelect
            className="ml-2 rounded border bg-background p-2"
            value={sport}
            onChange={(event) => {
              resetBoard();
              setSeasons([]);
              setSelected('');
              setPage(1);
              setSport(event.target.value);
            }}
          >
            {!sport && <option value="">Chưa chọn môn</option>}
            {sortSportOptions(sports).map((item) => (
              <option key={item.id} value={item.id}>
                {item.name}
              </option>
            ))}
          </NativeSearchableSelect>
        </label>
        {!historyMode && (
          <label>
            {"Mùa "}
            <NativeSearchableSelect
              className="ml-2 rounded border bg-background p-2"
              value={selected}
              onChange={(event) => {
                resetBoard();
                setPage(1);
                setSelected(event.target.value);
              }}
            >
              <option value="">Mùa hiện tại</option>
              {seasons.map((season) => (
                <option key={season.id} value={season.id}>
                  {season.name}
                </option>
              ))}
            </NativeSearchableSelect>
          </label>
        )}
      </div>
      {error && <SweetNotice>{error}</SweetNotice>}
      {sports?.length === 0 && <p>Chưa có môn thể thao.</p>}
      {!(historyMode ? history : board) && !error && (!sports || sport) && (
        <p role="status">Đang tải dữ liệu xếp hạng…</p>
      )}
      {historyMode && history && (
        <>
          {history.items.length === 0 && <p>Bạn chưa có thành tích theo mùa ở môn này.</p>}
          <ul className="divide-y">
            {history.items.map((item) => {
              const rank = item.final ?? item.current;
              return (
                <li key={item.season.id} className="py-3">
                  <h3 className="font-semibold">{item.season.name}</h3>
                  {rank ? (
                    <p>
                      Hạng {rank.position} · {rankTierLabel(rank.rankTier)} · {rank.ratingPoints}{" điểm · "}{rank.rankedMatches} trận
                      {rank.nextSeasonInitialRating != null && (
                        <> · {rank.nextSeasonInitialRating} điểm chuyển tiếp</>
                      )}
                    </p>
                  ) : (
                    <p>
                      {item.dataStatus === 'SCHEDULED'
                        ? 'Mùa chưa bắt đầu.'
                        : 'Chưa có kết quả cá nhân.'}
                    </p>
                  )}
                </li>
              );
            })}
          </ul>
          {history.total > history.size && (
            <div className="flex items-center gap-3">
              <Button
                variant="outline"
                disabled={page === 1}
                onClick={() => {
                  resetBoard();
                  setPage(page - 1);
                }}
              >
                Trang trước
              </Button>
              <span>Trang {page}</span>
              <Button
                variant="outline"
                disabled={page * history.size >= history.total}
                onClick={() => {
                  resetBoard();
                  setPage(page + 1);
                }}
              >
                Trang sau
              </Button>
            </div>
          )}
        </>
      )}
      {board?.season && (
        <h3 className="font-medium">
          {board.season.name}
          {board.dataStatus === 'PROVISIONAL_CLOSING' && ' · Đang chốt'}
        </h3>
      )}
      {board && board.items.length === 0 && (
        <p>
          {board.dataStatus === 'NO_CURRENT_SEASON'
            ? 'Môn này chưa có mùa đang diễn ra.'
            : board.dataStatus === 'SCHEDULED'
              ? 'Mùa này chưa bắt đầu.'
              : board.dataStatus === 'VOIDED_NO_ACHIEVEMENT'
                ? 'Mùa này đã hủy.'
                : 'Chưa có kết quả xếp hạng.'}
        </p>
      )}
      {board?.items.length > 0 && (
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead>
              <tr className="border-b">
                <th scope="col" className="p-2">
                  Hạng
                </th>
                <th scope="col" className="p-2">
                  Người chơi
                </th>
                <th scope="col" className="p-2">
                  Điểm
                </th>
                <th scope="col" className="p-2">
                  Bậc
                </th>
                <th scope="col" className="p-2">
                  Thắng / Hòa / Thua
                </th>
                {board.dataStatus === 'FINAL' && (
                  <th scope="col" className="p-2">
                    Điểm sang mùa sau
                  </th>
                )}
              </tr>
            </thead>
            <tbody>
              {board.items.map((row) => (
                <tr className="border-b" key={row.userId}>
                  <td className="p-2">{row.position}</td>
                  <td className="p-2 font-medium">{row.playerName}</td>
                  <td className="p-2">{row.ratingPoints}</td>
                  <td className="p-2">{rankTierLabel(row.rankTier)}</td>
                  <td className="p-2">
                    {row.wins} / {row.draws} / {row.losses}
                  </td>
                  {board.dataStatus === 'FINAL' && (
                    <td className="p-2">{row.nextSeasonInitialRating}</td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {board?.total > board?.size && (
        <div className="flex items-center gap-3">
          <Button
            variant="outline"
            disabled={page === 1}
            onClick={() => {
              resetBoard();
              setPage(page - 1);
            }}
          >
            Trang trước
          </Button>
          <span>Trang {page}</span>
          <Button
            variant="outline"
            disabled={page * board.size >= board.total}
            onClick={() => {
              resetBoard();
              setPage(page + 1);
            }}
          >
            Trang sau
          </Button>
        </div>
      )}
    </section>
  );
}
