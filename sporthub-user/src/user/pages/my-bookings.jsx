import {useEffect,useState} from 'react';
import {Link,useNavigate} from 'react-router-dom';
import {CalendarDays,Clock3,MapPin,Search,Users,Ticket,CheckCircle2,Plus,ArrowUpRight} from 'lucide-react';
import {Button} from '@/components/ui/button';
import {openPlayApi,displayOpenPlayTime} from '@/services/open-play';
import OpenPlayPublishDialog from '@/user/components/open-play-publish-dialog';
import './my-bookings.css';
const statuses={PENDING:'Chờ thanh toán',CONFIRMED:'Đã xác nhận',PAID:'Đã thanh toán',COMPLETED:'Hoàn tất',CANCELLED:'Đã hủy'};
const statusKey=value=>value==='CANCELED'?'CANCELLED':value;
export default function UserMyBookingsPage(){
  const navigate=useNavigate();const [bookings,setBookings]=useState(null),[error,setError]=useState(''),[selected,setSelected]=useState(null),[tab,setTab]=useState(''),[search,setSearch]=useState(''),[revision,setRevision]=useState(0);
  useEffect(()=>{const request=new AbortController();setError('');openPlayApi.myBookings(request.signal).then(rows=>{if(!request.signal.aborted)setBookings(rows);}).catch(()=>{if(!request.signal.aborted)setError('Không tải được lịch đặt sân.');});return()=>request.abort();},[revision]);
  const visible=(bookings??[]).filter(b=>(!tab||statusKey(b.status)===tab)&&[b.bookingCode,b.courtName,b.venueName,b.sportName].join(' ').toLocaleLowerCase('vi').includes(search.trim().toLocaleLowerCase('vi')));
  const confirmed=(bookings??[]).filter(b=>['CONFIRMED','PAID'].includes(b.status)).length;
  const eligible=(bookings??[]).filter(b=>b.openPlayEligible&&!b.openPlayId).length;
  return <main className="mb-page">
    <header className="mb-heading"><div><span className="mb-eyebrow">SPORTHUB / LỊCH CỦA BẠN</span><h1>Lịch đặt của tôi<span>.</span></h1><p>Giữ lịch chơi trong tầm tay. Sẵn sàng cho buổi hẹn trên sân.</p></div><Link className="mb-book-link" to="/venues"><Plus size={16}/>Đặt sân mới</Link></header>
    <div className="mb-stats"><div><span className="mb-stat-icon"><Ticket size={20}/></span><span>Tổng lượt đặt<strong>{bookings?.length??'—'}</strong></span></div><div><span className="mb-stat-icon"><CheckCircle2 size={20}/></span><span>Đã xác nhận / thanh toán<strong>{bookings?confirmed:'—'}</strong></span></div><div><span className="mb-stat-icon mb-stat-lime"><Users size={20}/></span><span>Có thể mở kèo<strong>{bookings?eligible:'—'}</strong></span></div></div>
    <section className="mb-filter" aria-label="Bộ lọc lịch đặt"><label className="mb-search"><span>Tìm lịch đặt</span><div><Search size={17} aria-hidden="true"/><input aria-label="Tìm mã đặt sân" placeholder="Mã đặt sân, tên sân hoặc cơ sở…" value={search} onChange={e=>setSearch(e.target.value)}/></div></label><label className="mb-status-filter"><span>Trạng thái</span><select value={tab} onChange={e=>setTab(e.target.value)}><option value="">Tất cả trạng thái</option>{Object.entries(statuses).map(([id,name])=><option key={id} value={id}>{name}</option>)}</select></label></section>
    <div className="mb-results"><h2>Lịch đã đặt</h2><span>{bookings?`${visible.length} lượt đặt phù hợp`:'Đang tải dữ liệu…'}</span></div>
    {error&&<div className="mb-empty"><p role="alert">{error}</p><Button variant="outline" onClick={()=>setRevision(n=>n+1)}>Thử lại</Button></div>}
    {bookings===null&&!error&&<p className="mb-empty" role="status">Đang tải lịch đặt…</p>}
    {bookings&&visible.length===0&&<div className="mb-empty"><CalendarDays size={32}/><h3>Chưa có lịch đặt phù hợp</h3><p>Thử thay đổi bộ lọc hoặc chọn một sân cho buổi chơi tiếp theo.</p>{(search||tab)&&<Button variant="outline" onClick={()=>{setSearch('');setTab('');}}>Xóa bộ lọc</Button>}</div>}
    <ul className="mb-list">{visible.map(booking=><li key={booking.id} className="mb-booking-card">
      <div className="mb-date" aria-hidden="true"><span>THÁNG {booking.startAt?.slice(5,7)||'—'}</span><strong>{booking.startAt?.slice(8,10)||'—'}</strong><small>{booking.startAt?.slice(0,4)||''}</small></div>
      <div className="mb-booking-content"><div className="mb-card-top"><span className="mb-sport">{booking.sportName||'Thể thao'}</span><span className={'mb-status mb-status-'+statusKey(booking.status)}><span/>{statuses[statusKey(booking.status)]||booking.status}</span></div>
        <h3>{booking.courtName||'Lượt đặt sân'}</h3><p className="mb-venue"><MapPin size={14}/>{booking.venueName}</p>
        {booking.startAt&&<p className="mb-time"><Clock3 size={14}/>{displayOpenPlayTime(booking)} <small>(giờ Việt Nam)</small></p>}
        <p className="mb-code"><Ticket size={12}/><span>Mã đặt sân: <span>{booking.bookingCode}</span></span></p>
      </div>
      <div className="mb-booking-action"><div className="mb-price"><span>Tổng tiền đặt sân</span><strong>{Number(booking.totalAmount).toLocaleString('vi-VN')} <small>VND</small></strong></div>
        {booking.openPlayId?<Link className="mb-view-play" to={'/open-play/'+booking.openPlayId}><Users size={15}/>Xem kèo<ArrowUpRight size={14}/></Link>:booking.openPlayEligible?<Button className="mb-create-play" onClick={()=>setSelected(booking)}><Users size={15}/>Tìm thêm người</Button>:<p className="mb-reason">{booking.openPlayReason}</p>}
        {(booking.openPlayEligible||booking.openPlayId)&&<span className="mb-action-hint">Kết nối đồng đội qua Open Play</span>}
      </div>
    </li>)}</ul>
    {selected&&<OpenPlayPublishDialog key={selected.id} booking={selected} onDismiss={()=>setSelected(null)} onPublished={session=>{setSelected(null);navigate('/open-play/'+session.id);}}/>}
  </main>;
}
