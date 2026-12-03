import { beforeEach, afterEach, describe, it, expect, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
vi.mock('@/services/bookingService', () => ({ bookingApi: { get:vi.fn(), payment:vi.fn(), paymentStatus:vi.fn(), pay:vi.fn() }, money:v=>v+'đ',apiError:()=> 'Lỗi API' }));
vi.mock('qrcode',()=>({default:{toDataURL:vi.fn().mockResolvedValue('data:image/png;base64,test')}}));
import { bookingApi } from '@/services/bookingService';
import UserPaymentPage from './payment';
const booking={id:7,bookingCode:'BK7',status:'PENDING',bookingDate:'2030-01-02',details:[],subtotal:100000,totalAmount:100000,discountAmount:0};
const receipt={id:9,bookingId:7,status:'PENDING',orderCode:1000000000000001,checkoutUrl:'https://pay.payos.vn/web/test',qrCode:'test-qr'};
beforeEach(()=>{vi.clearAllMocks();bookingApi.get.mockResolvedValue(booking);bookingApi.payment.mockResolvedValue(null);bookingApi.paymentStatus.mockResolvedValue({enabled:true});bookingApi.pay.mockResolvedValue(receipt);});
afterEach(()=>{cleanup();vi.useRealTimers();});
const show=()=>render(<MemoryRouter initialEntries={['/payment?bookingId=7']}><UserPaymentPage /></MemoryRouter>);
describe('payOS booking checkout',()=>{
  it('reloads the existing QR without creating another payment',async()=>{
    bookingApi.payment.mockResolvedValue(receipt);show();
    expect((await screen.findByRole('link',{name:'Mở trang thanh toán payOS'})).getAttribute('href')).toBe(receipt.checkoutUrl);
    expect(await screen.findByAltText('VietQR thanh toán payOS')).toBeTruthy();expect(bookingApi.pay).not.toHaveBeenCalled();
    expect(screen.queryByText('Thanh toán mock')).toBeNull();
  });
  it('creates once on repeated clicks and waits for backend confirmation',async()=>{
    show();const button=await screen.findByRole('button',{name:'Tạo QR payOS'});fireEvent.click(button);fireEvent.click(button);
    await screen.findByRole('link',{name:'Mở trang thanh toán payOS'});expect(bookingApi.pay).toHaveBeenCalledTimes(1);
    expect(screen.queryByText('Booking đã được xác nhận từ API. Không cần thanh toán lại.')).toBeNull();
  });
  it('disables payment when configuration is unavailable',async()=>{
    bookingApi.paymentStatus.mockResolvedValue({enabled:false});show();
    expect(await screen.findByText('payOS chưa được cấu hình. Vui lòng thử lại sau.')).toBeTruthy();
    expect(screen.getByRole('button',{name:'Tạo QR payOS'}).disabled).toBe(true);expect(bookingApi.pay).not.toHaveBeenCalled();
  });
  it('polls backend after reload and only then shows confirmation',async()=>{
    bookingApi.payment.mockResolvedValue(receipt);show();await screen.findByRole('link',{name:'Mở trang thanh toán payOS'});
    bookingApi.get.mockResolvedValue({...booking,status:'CONFIRMED'});
    await waitFor(()=>expect(screen.getByText('Booking đã được xác nhận từ API. Không cần thanh toán lại.')).toBeTruthy(),{timeout:6000});
  });
  it('blocks another transfer for a receipt requiring reconciliation',async()=>{
    bookingApi.payment.mockResolvedValue({...receipt,reconciliationReason:'AMOUNT_MISMATCH'});show();
    await screen.findByText(/Giao dịch cần đối soát/);expect(screen.queryByRole('link',{name:'Mở trang thanh toán payOS'})).toBeNull();
    expect(screen.getByRole('button',{name:'Tạo QR payOS'}).disabled).toBe(true);
  });
});
