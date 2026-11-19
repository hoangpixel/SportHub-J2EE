import { describe, it, expect, vi, beforeEach } from "vitest";
import { render, screen, waitFor, act } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import MessagesPage from "./messages";
import * as api from "@/services/supportService";
import axiosClient from "@/config/axiosClient";
import Swal from "sweetalert2";
const socket = vi.hoisted(() => ({ connect: null, notify: null }));
vi.mock("@/services/supportSocket", () => ({
  createSupportSocket: (token, connect) => {
    socket.connect = connect;
    return { activate() {}, deactivate() {} };
  },
  subscribeSupportInbox: (client, notify) => {
    socket.notify = notify;
    return { unsubscribe() {} };
  },
}));
vi.mock("@/components/shared", () => ({
  PageHeader: ({ children }) => <header>{children}</header>,
}));
vi.mock("@/config/axiosClient", () => ({ default: { get: vi.fn() } }));
vi.mock("sweetalert2", () => ({
  default: { fire: vi.fn().mockResolvedValue({}) },
}));
vi.mock("@/services/supportService", () => ({
  getStaffSupportConversations: vi.fn(),
  assignSupportConversation: vi.fn(),
  getSupportMessages: vi.fn(),
  sendStaffSupportMessage: vi.fn(),
  updateSupportConversationStatus: vi.fn(),
  getSupportEvents: vi.fn(),
  getSupportConversation: vi.fn(),
}));
const operator = {
  id: 10,
  fullName: "Nhân viên B",
  roles: ["STAFF"],
  permissions: ["VIEW_SUPPORT", "MANAGE_SUPPORT"],
};
const conversation = {
  id: 1,
  subject: "Thanh toán",
  status: "OPEN",
  customer: { id: 2, fullName: "Khách hàng A", username: "customer" },
  assignedStaff: null,
  lastMessageAt: "2026-11-04T21:00:00",
};
const first = {
  id: 1,
  content: "Tin nhắn đang mở",
  sender: conversation.customer,
  sentAt: "2026-11-04T21:00:00",
};
beforeEach(() => {
  Object.values(api).forEach((f) => f.mockReset());
  axiosClient.get.mockResolvedValue({ data: operator });
  api.getStaffSupportConversations.mockResolvedValue({
    data: { content: [conversation], last: true },
  });
  api.getSupportConversation.mockResolvedValue({ data: conversation });
  api.getSupportMessages.mockResolvedValue({
    data: { content: [first], last: true },
  });
  api.getSupportEvents.mockResolvedValue({ data: { content: [], last: true } });
  localStorage.setItem("accessToken", "fixture");
  socket.connect = null;
  socket.notify = null;
});
describe("Admin realtime conversation", () => {
  it("keeps message DOM and the list visible during a delayed realtime refresh", async () => {
    render(<MessagesPage />);
    const message = await screen.findByText(first.content);
    await act(async () => socket.connect());
    await waitFor(() => expect(socket.notify).toBeTypeOf("function"));
    let finish;
    api.getSupportMessages.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          finish = resolve;
        }),
    );
    act(() => {
      socket.notify();
    });
    await waitFor(() => expect(finish).toBeTypeOf("function"));
    expect(screen.getByText(first.content)).toBe(message);
    expect(screen.queryByText("Đang tải tin nhắn...")).toBeNull();
    expect(screen.queryByText("Đang tải hội thoại...")).toBeNull();
    await act(async () => finish({ data: { content: [first], last: true } }));
    expect(screen.getByText(first.content)).toBe(message);
  });
  it("allows replying without claiming, updates the operator and deduplicates REST plus realtime", async () => {
    const user = userEvent.setup();
    render(<MessagesPage />);
    await screen.findByText(first.content);
    const input = screen.getByPlaceholderText("Nhập tin nhắn...");
    expect(screen.queryByRole("button", { name: "Nhận xử lý" })).toBeNull();
    const reply = {
      id: 2,
      content: "Nhân viên trả lời ngay",
      sender: operator,
      sentAt: "2026-11-04T21:00:01",
    };
    api.sendStaffSupportMessage.mockResolvedValue({ data: reply });
    await user.type(input, reply.content);
    await user.click(screen.getByRole("button", { name: "Gửi tin nhắn" }));
    await screen.findByText(reply.content);
    expect(api.sendStaffSupportMessage).toHaveBeenCalledWith(1, reply.content);
    expect(screen.getAllByText("Nhân viên B").length).toBeGreaterThan(0);
    api.getSupportConversation.mockResolvedValue({
      data: { ...conversation, assignedStaff: operator },
    });
    api.getStaffSupportConversations.mockResolvedValue({
      data: {
        content: [{ ...conversation, assignedStaff: operator }],
        last: true,
      },
    });
    api.getSupportMessages.mockResolvedValue({
      data: { content: [reply, first], last: true },
    });
    await act(async () => socket.connect());
    await act(async () => socket.notify());
    await waitFor(() =>
      expect(screen.getAllByText(reply.content)).toHaveLength(1),
    );
  });
});

describe('Support capability presentation',()=>{
  it('retains multiline public TEXT literally without interpreting markup or splitting message identity',async()=>{
    const content='First synthetic line\n<em>literal text</em>\n'+'LongToken'.repeat(120);
    api.getSupportMessages.mockResolvedValue({data:{content:[{...first,content,messageType:'TEXT'}],last:true}});
    render(<MessagesPage />);
    const paragraph=await screen.findByText((_,element)=>element.tagName==='P'&&element.textContent===content);
    expect(paragraph.textContent).toBe(content);expect(paragraph.querySelector('em')).toBeNull();
    await act(async()=>socket.connect());await act(async()=>socket.notify());
    await waitFor(()=>expect(screen.getAllByText((_,element)=>element.tagName==='P'&&element.textContent===content)).toHaveLength(1));
  });
  it.each([
    ['STAFF',['VIEW_SUPPORT'],'OPEN',null,false,false],
    ['STAFF',['MANAGE_SUPPORT'],'OPEN',null,true,false],
    ['STAFF',['VIEW_SUPPORT','MANAGE_SUPPORT'],'OPEN',10,true,true],
    ['STAFF',['MANAGE_SUPPORT'],'RESOLVED',10,true,true],
    ['STAFF',['MANAGE_SUPPORT'],'CLOSED',10,true,false],
    ['ADMIN',[],'OPEN',null,true,true],
    ['OWNER',['MANAGE_SUPPORT'],'OPEN',null,true,true],
    ['OWNER',['VIEW_SUPPORT'],'OPEN',null,false,false],
    ['STAFF',['MANAGE_SUPPORT'],'OPEN',99,true,false],
  ])('%s %j %s assigned=%s create=%s status=%s',async(role,permissions,status,assigned,createAllowed,statusAllowed)=>{
    axiosClient.get.mockResolvedValue({data:{...operator,roles:[role],permissions}});
    const c={...conversation,status,assignedStaff:assigned?{id:assigned,fullName:'Assigned operator'}:null};
    api.getStaffSupportConversations.mockResolvedValue({data:{content:[c],last:true}});
    api.getSupportConversation.mockResolvedValue({data:c});
    render(<MessagesPage />);await screen.findByText(first.content);
    expect(!!screen.queryByRole('button',{name:'+ Tạo cuộc hội thoại'})).toBe(createAllowed);
    expect(!!screen.queryByRole('button',{name:'Đóng',exact:true})).toBe(statusAllowed);
    expect(!!screen.queryByRole('button',{name:'Đã xử lý',exact:true})).toBe(statusAllowed&&status==='OPEN');
    expect(!!screen.queryByRole('button',{name:'Mở lại',exact:true})).toBe(status==='CLOSED'&&(role==='ADMIN'||role==='OWNER'));
    expect(api.updateSupportConversationStatus).not.toHaveBeenCalled();
    if(!permissions.includes('MANAGE_SUPPORT')&&role!=='ADMIN')expect(screen.queryByRole('button',{name:'Gửi tin nhắn'})).toBeNull();
  });

  it('labels search/filter/composer and preserves Enter reply and filtering',async()=>{
    render(<MessagesPage />);await screen.findByText(first.content);
    const search=screen.getByLabelText('Tìm hội thoại'),filter=screen.getByLabelText('Lọc trạng thái'),composer=screen.getByLabelText('Phản hồi công khai');
    expect(new Set([search.id,filter.id,composer.id]).size).toBe(3);
    for(const e of [search,filter,composer])expect(e.labels.length).toBe(1);
    await userEvent.type(search,'not-found');expect(search.value).toBe('not-found');
    await userEvent.clear(search);
    api.sendStaffSupportMessage.mockResolvedValue({data:{...first,id:2,content:'Synthetic reply',sender:operator}});
    await userEvent.type(composer,'Synthetic reply{Enter}');
    await waitFor(()=>expect(api.sendStaffSupportMessage).toHaveBeenCalledWith(1,'Synthetic reply'));
    await userEvent.selectOptions(filter,'RESOLVED');
    await waitFor(()=>expect(api.getStaffSupportConversations).toHaveBeenCalledWith('RESOLVED',0,50));
  });

  it('does not claim status success when previously permitted mutation returns 403',async()=>{
    axiosClient.get.mockResolvedValue({data:{...operator,roles:['ADMIN']}});
    api.updateSupportConversationStatus.mockRejectedValue({response:{status:403,data:{message:'Quyền đã bị thu hồi'}}});
    render(<MessagesPage />);await screen.findByText(first.content);
    await userEvent.click(screen.getByRole('button',{name:'Đã xử lý',exact:true}));
    await waitFor(()=>expect(Swal.fire).toHaveBeenCalledWith(expect.objectContaining({icon:'error',text:'Quyền đã bị thu hồi'})));
    expect(screen.getByRole('button',{name:'Đã xử lý',exact:true})).toBeTruthy();
  });

  it('renders no conversation mutations when scoped list is empty',async()=>{
    api.getStaffSupportConversations.mockResolvedValue({data:{content:[],last:true}});
    render(<MessagesPage />);await screen.findByText('Chọn một hội thoại để bắt đầu xử lý.');
    expect(screen.queryByRole('button',{name:'Đóng',exact:true})).toBeNull();
    expect(screen.queryByRole('button',{name:'Gửi tin nhắn'})).toBeNull();
    expect(api.sendStaffSupportMessage).not.toHaveBeenCalled();
  });
});
