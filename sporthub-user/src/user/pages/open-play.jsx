import { useState } from 'react';
import { ArrowRight, CalendarDays, Clock, MapPin, Search, SlidersHorizontal, Users } from 'lucide-react';
import { LocationFilters, locationSelectClass } from '@/user/components/location-filters';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog';

function dateAfter(days) {
  const date = new Date();
  date.setDate(date.getDate() + days);
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;
}

const demoGames = [
  { id: 1, title: 'Tan làm, ra sân cầu lông!', sport: 'Cầu lông', image: 'badminton', district: 'Bình Thạnh', venue: 'Sân cầu lông Bình Minh', days: 1, time: '18:00 – 20:00', level: 'Trung bình', joined: 4, capacity: 6, price: 70000, host: 'Minh Anh', note: 'Giao lưu đánh đôi, luân phiên đổi cặp. Mang theo vợt cá nhân, chi phí dự kiến đã bao gồm cầu.' },
  { id: 2, title: 'Pickleball cùng những người bạn mới', sport: 'Pickleball', image: 'pickleball', district: 'Thủ Đức', venue: 'Sân Riverside', days: 1, time: '19:00 – 21:00', level: 'Mới bắt đầu', joined: 3, capacity: 8, price: 90000, host: 'Hoàng Nam', note: 'Chào đón người mới. Cùng làm quen luật chơi và luyện tập nhẹ trước khi chia đội.' },
  { id: 3, title: 'Bóng đá giao hữu — thiếu 2 đồng đội', sport: 'Bóng đá', image: 'football', district: 'Quận 7', venue: 'Sân bóng Nam Sài Gòn', days: 2, time: '17:00 – 18:30', level: 'Trung bình', joined: 12, capacity: 14, price: 60000, host: 'Quốc Huy', note: 'Đá giao hữu sân 7, ưu tiên tinh thần fair-play. Vui lòng có mặt trước giờ bóng lăn 15 phút.' },
  { id: 4, title: 'Tennis buổi sáng, khởi đầu năng động', sport: 'Tennis', image: 'tennis', district: 'Bình Thạnh', venue: 'Sân tennis Thanh Đa', days: 2, time: '07:00 – 09:00', level: 'Khá', joined: 4, capacity: 4, price: 120000, host: 'Thu Hà', note: 'Buổi giao lưu đánh đôi dành cho người đã có kinh nghiệm. Hiện buổi chơi đã đủ người.' },
  { id: 5, title: 'Bóng rổ 3x3 — cùng nhau lên sân', sport: 'Bóng rổ', image: 'basketball', district: 'Thủ Đức', venue: 'Sân thể thao Linh Trung', days: 3, time: '16:00 – 18:00', level: 'Mọi trình độ', joined: 4, capacity: 6, price: 40000, host: 'Gia Bảo', note: 'Chơi 3x3 vui vẻ, chia đội cân bằng theo trình độ. Mang theo giày thể thao và nước uống.' },
  { id: 6, title: 'Cầu lông nhẹ nhàng cho người mới', sport: 'Cầu lông', image: 'badminton', district: 'Quận 7', venue: 'Sân cầu lông Tân Phong', days: 4, time: '09:00 – 11:00', level: 'Mới bắt đầu', joined: 2, capacity: 6, price: 65000, host: 'Ngọc Linh', note: 'Cùng tập những kỹ thuật cơ bản và giao lưu. Không yêu cầu kinh nghiệm thi đấu.' },
];

const formatPrice = (price) => `${price.toLocaleString('vi-VN')}đ`;
const formatDate = (date) => new Date(`${date}T12:00:00`).toLocaleDateString('vi-VN', { weekday: 'short', day: '2-digit', month: '2-digit' });
const normalize = (value) => value.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/đ/g, 'd');
const selectClass = locationSelectClass;

export default function UserOpenPlayPage() {
  const [games] = useState(() => demoGames.map((game) => ({ ...game, date: dateAfter(game.days), ward: game.district === 'Bình Thạnh' ? 'Phường 25' : game.district === 'Quận 7' ? 'Phường Tân Phong' : 'Phường Linh Trung' })));
  const [search, setSearch] = useState('');
  const [sport, setSport] = useState('');
  const [location, setLocation] = useState({ province: '', district: '', ward: '' });
  const [joinedIds, setJoinedIds] = useState([]);
  const [tab, setTab] = useState('all');
  const [level, setLevel] = useState('');
  const [date, setDate] = useState('');
  const [onlyAvailable, setOnlyAvailable] = useState(false);
  const [sort, setSort] = useState('soonest');
  const [selectedGame, setSelectedGame] = useState(null);
  const participantCount = (game) => game.joined + (joinedIds.includes(game.id) ? 1 : 0);
  const normalizeArea = (value) => normalize(value).replace(/^(thanh pho |tp\. |quan )/, '');
  const filteredGames = games.filter((game) => (
    (!sport || game.sport === sport)
    && (!location.province || location.province === 'Thành phố Hồ Chí Minh')
    && (!location.district || normalizeArea(game.district) === normalizeArea(location.district))
    && (!location.ward || game.ward === location.ward)
    && (!level || game.level === level)
    && (tab === 'all' || joinedIds.includes(game.id))
    && (!date || game.date === date)
    && (!onlyAvailable || participantCount(game) < game.capacity)
    && normalize(`${game.title} ${game.venue} ${game.district}`).includes(normalize(search.trim()))
  )).sort((first, second) => sort === 'price' ? first.price - second.price : `${first.date}${first.time}`.localeCompare(`${second.date}${second.time}`));

  function resetFilters() {
    setSearch('');
    setSport('');
    setLocation({ province: '', district: '', ward: '' });
    setLevel('');
    setDate('');
    setOnlyAvailable(false);
    setSort('soonest');
  }

  return (
    <div className="mx-auto max-w-7xl space-y-7 px-4 py-8 sm:px-6 lg:px-8">
      <section className="rounded-3xl border border-primary/20 bg-gradient-to-br from-primary/10 via-card to-card px-6 py-9 sm:px-9">
        <p className="text-[11px] font-bold uppercase tracking-widest text-primary">Open Play · Kết nối người chơi</p>
        <h1 className="mt-4 text-3xl font-black tracking-tight sm:text-4xl">Tìm kèo hay. Gặp đồng đội mới.</h1>
        <p className="mt-3 text-sm leading-6 text-muted-foreground">Chưa đủ người chơi? Khám phá các buổi giao lưu phù hợp với môn thể thao, khu vực và trình độ của bạn.</p>
        <div className="mt-5 flex flex-wrap gap-3 text-xs"><span className="rounded-full border border-primary/25 bg-card px-4 py-2">{games.filter((game) => participantCount(game) < game.capacity).length} kèo đang tìm người</span><span className="rounded-full border border-primary/25 bg-card px-4 py-2">{joinedIds.length} kèo đã tham gia</span></div>
      </section>
      <p className="rounded-2xl border border-dashed border-primary/30 bg-primary/5 px-4 py-3 text-xs leading-5 text-muted-foreground">Bản demo Open Play: dữ liệu mẫu; tham gia/rời kèo chỉ có hiệu lực trong trang hiện tại và được đặt lại khi tải lại hoặc rời trang. Chưa kết nối API hay thanh toán.</p>
      <div className="grid items-start gap-7 lg:grid-cols-[260px_minmax(0,1fr)]">
        <aside aria-label="Bộ lọc tìm kèo" className="space-y-5 rounded-3xl border border-border bg-card p-5">
          <div className="flex items-center justify-between gap-2"><h2 className="text-sm font-bold">Bộ lọc tìm kèo</h2><button type="button" onClick={resetFilters} className="text-xs text-primary hover:underline">↻ Xóa lọc</button></div>
          <label className="block space-y-2 text-xs"><span>Môn thể thao</span><select value={sport} onChange={(event) => setSport(event.target.value)} className={selectClass}><option value="">Tất cả môn</option>{[...new Set(games.map((game) => game.sport))].map((name) => <option key={name}>{name}</option>)}</select></label>
          <LocationFilters value={location} onChange={setLocation} className="space-y-5" />
          <p className="text-[10px] leading-5 text-muted-foreground">Bộ địa chỉ 3 cấp trước tháng 7/2025, có quận/huyện. Có dữ liệu dự phòng khi API không khả dụng.</p>
          <label className="block space-y-2 text-xs"><span>Ngày chơi</span><Input type="date" value={date} onChange={(event) => setDate(event.target.value)} className="h-10" /></label>
          <label className="block space-y-2 text-xs"><span>Trình độ</span><select value={level} onChange={(event) => setLevel(event.target.value)} className={selectClass}><option value="">Tất cả trình độ</option>{[...new Set(games.map((game) => game.level))].map((name) => <option key={name}>{name}</option>)}</select></label>
          <label className="flex cursor-pointer items-center gap-2 text-xs"><input type="checkbox" checked={onlyAvailable} onChange={(event) => setOnlyAvailable(event.target.checked)} className="size-4 accent-primary" /> Chỉ hiện kèo còn chỗ</label>
        </aside>
        <section aria-label="Danh sách kèo" className="min-w-0 space-y-5">
          <div className="relative"><Search className="absolute left-3 top-3 size-4 text-muted-foreground" /><Input aria-label="Tìm tên kèo, tên sân, khu vực" value={search} onChange={(event) => setSearch(event.target.value)} placeholder="Tìm tên kèo, tên sân, khu vực…" className="h-10 rounded-xl border-primary/25 bg-card pl-10" /></div>
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex rounded-2xl border border-primary/20 bg-primary/10 p-1" aria-label="Loại kèo">
              {[['all', 'Tất cả kèo'], ['joined', 'Đã tham gia (' + joinedIds.length + ')']].map(([value, label]) => <button key={value} type="button" aria-pressed={tab === value} onClick={() => setTab(value)} className={'rounded-xl px-3 py-2 text-xs font-semibold ' + (tab === value ? 'bg-card text-primary shadow-sm' : 'text-muted-foreground')}>{label}</button>)}
            </div>
            <select aria-label="Sắp xếp kèo" value={sort} onChange={(event) => setSort(event.target.value)} className="h-9 rounded-xl border border-primary/25 bg-card px-3 text-xs"><option value="soonest">Ngày chơi gần nhất</option><option value="price">Chi phí thấp nhất</option></select>
          </div>
          <p aria-live="polite" className="text-sm text-muted-foreground">{filteredGames.length} kèo phù hợp</p>
        {filteredGames.length ? <div className="grid gap-5 md:grid-cols-2">
          {filteredGames.map((game) => {
            const remaining = game.capacity - participantCount(game);
            return (
              <article key={game.id} className="flex flex-col overflow-hidden rounded-2xl border border-border bg-card shadow-sm transition-shadow hover:shadow-md">
                <div className="relative h-44 overflow-hidden">
                  <img src={`/images/venue-${game.image}.png`} alt={`Sân ${game.sport.toLowerCase()} minh họa`} loading="lazy" className="h-full w-full object-cover" />
                  <span className="absolute left-4 top-4 rounded-full bg-card px-3 py-1 text-xs font-bold">{game.sport}</span>
                  <span className={`absolute right-4 bottom-4 rounded-full px-3 py-1 text-xs font-bold ${remaining ? 'bg-primary text-primary-foreground' : 'bg-muted text-muted-foreground'}`}>{remaining ? `Còn ${remaining} chỗ` : 'Đã đủ người'}</span>
                </div>
                <div className="flex flex-1 flex-col gap-4 p-5">
                  <div><p className="mb-2 text-[10px] font-semibold uppercase tracking-wide text-primary">{game.level}</p><h3 className="text-lg font-bold leading-snug">{game.title}</h3></div>
                  <div className="space-y-2 text-sm text-muted-foreground">
                    <p className="flex items-start gap-2"><MapPin className="mt-0.5 size-4 shrink-0" />{game.venue} · {game.district}</p>
                    <p className="flex items-center gap-2"><CalendarDays className="size-4" />{formatDate(game.date)}</p>
                    <p className="flex items-center gap-2"><Clock className="size-4" />{game.time}</p>
                  </div>
                  <div className="mt-auto">
                    <div className="mb-2 flex justify-between text-xs"><span className="flex items-center gap-1.5"><Users className="size-4 text-primary" />{participantCount(game)}/{game.capacity} người</span><span className="text-muted-foreground">Chủ kèo: {game.host}</span></div>
                    <div role="progressbar" aria-label="Số người tham gia" aria-valuenow={participantCount(game)} aria-valuemin={0} aria-valuemax={game.capacity} className="h-1.5 overflow-hidden rounded-full bg-muted"><div className="h-full rounded-full bg-primary" style={{ width: `${participantCount(game) / game.capacity * 100}%` }} /></div>
                  </div>
                  <div className="flex items-center justify-between gap-2 border-t border-border pt-4"><div><p className="text-lg font-extrabold text-primary">{formatPrice(game.price)}<span className="text-xs font-normal text-muted-foreground"> / người</span></p><p className="text-xs text-muted-foreground">Chi phí dự kiến</p></div><Button onClick={() => setSelectedGame(game)} variant="outline" aria-label={`Xem chi tiết: ${game.title}`}>Chi tiết <ArrowRight className="size-4" /></Button></div>
                </div>
              </article>
            );
          })}
        </div> : <div className="rounded-2xl border border-dashed border-border bg-card px-6 py-16 text-center"><Search className="mx-auto mb-4 size-10 text-muted-foreground" /><h3 className="text-lg font-bold">Chưa tìm thấy kèo phù hợp</h3><p className="mt-2 mb-5 text-sm text-muted-foreground">Thử đổi ngày chơi, khu vực hoặc môn thể thao nhé.</p><Button variant="outline" onClick={resetFilters}>Xóa bộ lọc</Button></div>}
        </section>
      </div>

      <Dialog open={Boolean(selectedGame)} onOpenChange={(open) => { if (!open) setSelectedGame(null); }}>
        <DialogContent className="max-h-[85vh] overflow-y-auto sm:max-w-lg">
          {selectedGame && <>
            <DialogHeader><DialogTitle>{selectedGame.title}</DialogTitle><DialogDescription>Open Play · {selectedGame.sport} · Dữ liệu minh họa</DialogDescription></DialogHeader>
            <div className="space-y-4 text-sm">
              <p className="flex gap-2"><MapPin className="size-4 shrink-0 text-primary" />{selectedGame.venue} · {selectedGame.district}, TP. Hồ Chí Minh</p>
              <p className="flex gap-2"><CalendarDays className="size-4 shrink-0 text-primary" />{formatDate(selectedGame.date)} · {selectedGame.time}</p>
              <div className="grid grid-cols-2 gap-3 rounded-xl bg-muted p-4"><p>Trình độ<br /><strong>{selectedGame.level}</strong></p><p>Người tham gia<br /><strong>{participantCount(selectedGame)}/{selectedGame.capacity}</strong></p><p>Chủ kèo<br /><strong>{selectedGame.host}</strong></p><p>Dự kiến / người<br /><strong>{formatPrice(selectedGame.price)}</strong></p></div>
              <p className="leading-6 text-muted-foreground">{selectedGame.note}</p>
              <p className="rounded-lg bg-primary/5 p-3 text-muted-foreground">Tham gia/rời kèo chỉ là mô phỏng trong phiên xem trang, không giữ chỗ thật và không thu phí.</p>
              <Button className="w-full" disabled={!joinedIds.includes(selectedGame.id) && participantCount(selectedGame) >= selectedGame.capacity} onClick={() => setJoinedIds((ids) => ids.includes(selectedGame.id) ? ids.filter((id) => id !== selectedGame.id) : [...ids, selectedGame.id])}>{joinedIds.includes(selectedGame.id) ? 'Rời kèo (demo)' : participantCount(selectedGame) >= selectedGame.capacity ? 'Kèo đã đủ người' : 'Tham gia kèo (demo)'}</Button>
            </div>
          </>}
        </DialogContent>
      </Dialog>
    </div>
  );
}
