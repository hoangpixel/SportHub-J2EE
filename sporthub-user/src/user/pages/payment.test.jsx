import { beforeEach, afterEach, describe, it, expect, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup, act } from '@testing-library/react';
import { MemoryRouter, useNavigate } from 'react-router-dom';
vi.mock('@/services/bookingService', () => ({ bookingApi: { get:vi.fn(), payment:vi.fn(), paymentStatus:vi.fn(), pay:vi.fn() }, money:v=>v+'đ',apiError:()=> 'Lỗi API' }));
vi.mock('qrcode',()=>({default:{toDataURL:vi.fn().mockResolvedValue('data:image/png;base64,test')}}));
import { bookingApi } from '@/services/bookingService';
import UserPaymentPage from './payment';
const booking={id:7,bookingCode:'BK7',status:'PENDING',bookingDate:'2030-01-02',details:[],subtotal:100000,totalAmount:100000,discountAmount:0};
const receipt={id:9,bookingId:7,status:'PENDING',orderCode:1000000000000001,checkoutUrl:'https://pay.payos.vn/web/test',qrCode:'test-qr'};
beforeEach(()=>{vi.clearAllMocks();bookingApi.get.mockResolvedValue(booking);bookingApi.payment.mockResolvedValue(null);bookingApi.paymentStatus.mockResolvedValue({enabled:true});bookingApi.pay.mockResolvedValue(receipt);});
afterEach(()=>{cleanup();vi.useRealTimers();});
const show=()=>render(<MemoryRouter initialEntries={['/payment?bookingId=7']}><UserPaymentPage /></MemoryRouter>);
function NavigablePayment() {
  const navigate = useNavigate();
  return <><button onClick={() => navigate('/payment?bookingId=8')}>Booking tiếp theo</button><UserPaymentPage /></>;
}
const switchable = () => render(<MemoryRouter initialEntries={['/payment?bookingId=7']}><NavigablePayment /></MemoryRouter>);
describe('payOS booking checkout',()=>{
  it('opens one QR automatically when redirected from booking confirmation', async () => {
    render(<MemoryRouter initialEntries={[{ pathname: '/payment', search: '?bookingId=7', state: { createQr: true } }]}>
      <UserPaymentPage />
    </MemoryRouter>);
    await screen.findByRole('link', { name: 'Mở trang thanh toán payOS' });
    expect(bookingApi.pay).toHaveBeenCalledExactlyOnceWith(7);
  });
  it('ignores a payment response after navigating to another booking', async () => {
    let resolvePayment;
    bookingApi.pay.mockImplementationOnce(() => new Promise(resolve => { resolvePayment = resolve; }));
    bookingApi.get.mockImplementation(id => Promise.resolve(String(id) === '8' ? {...booking,id:8,bookingCode:'BK8'} : booking));
    switchable(); fireEvent.click(await screen.findByRole('button',{name:'Tạo QR payOS'}));
    await waitFor(() => expect(bookingApi.pay).toHaveBeenCalledTimes(1));
    fireEvent.click(screen.getByText('Booking tiếp theo')); await screen.findByText('BK8');
    await act(async () => { resolvePayment(receipt); });
    await waitFor(() => expect(screen.getByRole('button',{name:'Tạo QR payOS'}).disabled).toBe(false));
    expect(screen.queryByRole('link',{name:'Mở trang thanh toán payOS'})).toBeNull();
    expect(screen.getByText('BK8')).toBeTruthy();
  });
  it('ignores a manual refresh response for the previous booking', async () => {
    let resolveRefresh;
    bookingApi.get.mockImplementation(id => Promise.resolve(String(id) === '8' ? {...booking,id:8,bookingCode:'BK8'} : booking));
    switchable(); await screen.findByText('BK7');
    bookingApi.get.mockImplementationOnce(() => new Promise(resolve => { resolveRefresh = resolve; }));
    fireEvent.click(screen.getByRole('button',{name:'Cập nhật trạng thái'}));
    fireEvent.click(screen.getByText('Booking tiếp theo')); await screen.findByText('BK8');
    await act(async () => { resolveRefresh(booking); });
    await waitFor(() => expect(screen.getByRole('button',{name:'Cập nhật trạng thái'}).disabled).toBe(false));
    expect(screen.getByText('BK8')).toBeTruthy(); expect(screen.queryByText('BK7')).toBeNull();
  });
  it('reloads the existing QR without creating another payment',async()=>{
    bookingApi.payment.mockResolvedValue(receipt);show();
    expect((await screen.findByRole('link',{name:'Mở trang thanh toán payOS'})).getAttribute('href')).toBe(receipt.checkoutUrl);
    expect(await screen.findByAltText('VietQR thanh toán payOS')).toBeTruthy();expect(bookingApi.pay).not.toHaveBeenCalled();
    expect(screen.queryByText('Thanh toán mock')).toBeNull();
  });
  it('creates once on repeated clicks and waits for backend confirmation',async()=>{
    show();const button=await screen.findByRole('button',{name:'Tạo QR payOS'});fireEvent.click(button);fireEvent.click(button);
    await screen.findByRole('link',{name:'Mở trang thanh toán payOS'});expect(bookingApi.pay).toHaveBeenCalledTimes(1);
    expect(screen.queryByText('Lịch của bạn đã được xác nhận. Bạn không cần thanh toán lại.')).toBeNull();
  });
  it('disables payment when configuration is unavailable',async()=>{
    bookingApi.paymentStatus.mockResolvedValue({enabled:false});show();
    expect(await screen.findByText('payOS hiện chưa khả dụng. Vui lòng thử lại sau.')).toBeTruthy();
    expect(screen.getByRole('button',{name:'Tạo QR payOS'}).disabled).toBe(true);expect(bookingApi.pay).not.toHaveBeenCalled();
  });
  it('polls backend after reload and only then shows confirmation',async()=>{
    bookingApi.payment.mockResolvedValue(receipt);show();await screen.findByRole('link',{name:'Mở trang thanh toán payOS'});
    bookingApi.get.mockResolvedValue({...booking,status:'CONFIRMED'});
    await waitFor(()=>expect(screen.getByText('Lịch của bạn đã được xác nhận. Bạn không cần thanh toán lại.')).toBeTruthy(),{timeout:6000});
  });
  it('blocks another transfer for a receipt requiring reconciliation',async()=>{
    bookingApi.payment.mockResolvedValue({...receipt,reconciliationReason:'AMOUNT_MISMATCH'});show();
    await screen.findByText(/Giao dịch cần đối soát/);expect(screen.queryByRole('link',{name:'Mở trang thanh toán payOS'})).toBeNull();
    expect(screen.getByRole('button',{name:'Tạo QR payOS'}).disabled).toBe(true);
  });
  it('summarizes confirmed court hours and shows the receipt without checkout', async () => {
    bookingApi.get.mockResolvedValue({ ...booking, status:'CONFIRMED', details:[
      { courtId:1, courtName:'Sân 1', startTime:'08:00:00', endTime:'08:30:00' },
      { courtId:1, courtName:'Sân 1', startTime:'08:30:00', endTime:'09:00:00' },
    ] });
    bookingApi.payment.mockResolvedValue({ ...receipt, status:'COMPLETED' });
    show();
    await screen.findByRole('heading', { name:'Đặt sân đã xác nhận' });
    expect(screen.getByText('08:00–09:00')).toBeTruthy();
    expect(screen.getByRole('link', { name:'Về lịch đặt' }).getAttribute('href')).toBe('/my-bookings');
    expect(screen.getByText('Giao dịch payOS').closest('details').open).toBe(false);
    expect(screen.queryByRole('link', { name:'Mở trang thanh toán payOS' })).toBeNull();
  });
});
