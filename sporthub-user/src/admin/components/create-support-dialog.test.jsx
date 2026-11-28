// Test feature state separately from SweetAlert presentation (covered by sweet-notice.test.jsx).
vi.mock('@/components/shared/sweet-notice', () => ({ default: ({ children, icon }) => <div role={icon === 'success' ? 'status' : 'alert'}>{children}</div> }));
import { StrictMode, useState } from 'react';
import { beforeEach, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import CreateSupportDialog from './create-support-dialog';
import { createStaffSupportConversation } from '@/services/supportService';
vi.mock('@/services/supportService',()=>({createStaffSupportConversation:vi.fn()}));
vi.mock('./support-customer-select',()=>({default:({onChange,disabled})=><button type="button" disabled={disabled} onClick={()=>onChange({id:100})}>Synthetic customer</button>}));
beforeEach(()=>{createStaffSupportConversation.mockReset();});
function Harness(){const[open,setOpen]=useState(false);return <><button onClick={()=>setOpen(true)}>Create trigger</button>{open&&<CreateSupportDialog onClose={()=>setOpen(false)} onCreated={()=>setOpen(false)}/>}</>;}
async function setup(){render(<StrictMode><Harness/></StrictMode>);const trigger=screen.getByRole('button',{name:'Create trigger'});trigger.getClientRects=()=>trigger.hidden?[]:[{}];await userEvent.click(trigger);return{trigger,dialog:screen.getByRole('dialog')};}
it.each(['native Escape','Cancel'])('restores the invoking visible trigger after %s dismissal in StrictMode',async(mode)=>{
  const{trigger,dialog}=await setup();screen.getByLabelText('Nội dung tin nhắn').focus();
  if(mode==='native Escape')fireEvent(dialog,new Event('cancel',{cancelable:true}));else await userEvent.click(screen.getByRole('button',{name:'Hủy'}));
  await waitFor(()=>expect(screen.queryByRole('dialog')).toBeNull());expect(document.activeElement).toBe(trigger);
});
it('blocks cancellation while creating and returns focus on successful dismissal',async()=>{
  let finish;createStaffSupportConversation.mockReturnValue(new Promise(resolve=>{finish=resolve;}));
  const{trigger,dialog}=await setup();await userEvent.click(screen.getByRole('button',{name:'Synthetic customer'}));
  await userEvent.type(screen.getByLabelText('Nội dung tin nhắn'),'Synthetic first reply');await userEvent.click(screen.getByRole('button',{name:'Tạo & gửi tin nhắn'}));
  fireEvent(dialog,new Event('cancel',{cancelable:true}));expect(screen.getByRole('dialog')).toBe(dialog);expect(screen.getByRole('button',{name:'Hủy'}).disabled).toBe(true);
  expect(createStaffSupportConversation).toHaveBeenCalledTimes(1);
  await act(async()=>finish({data:{id:1}}));expect(screen.queryByRole('dialog')).toBeNull();expect(document.activeElement).toBe(trigger);
});
it('does not focus an invoking control that has become hidden',async()=>{
  const{trigger,dialog}=await setup();trigger.hidden=true;const focus=vi.spyOn(trigger,'focus');
  fireEvent(dialog,new Event('cancel',{cancelable:true}));await waitFor(()=>expect(screen.queryByRole('dialog')).toBeNull());expect(focus).not.toHaveBeenCalled();
});
it('retains the dialog and draft when creation fails',async()=>{
  createStaffSupportConversation.mockRejectedValue({response:{status:403,data:{message:'Synthetic permission revoked'}}});
  await setup();await userEvent.click(screen.getByRole('button',{name:'Synthetic customer'}));await userEvent.type(screen.getByLabelText('Nội dung tin nhắn'),'Synthetic draft');
  await userEvent.click(screen.getByRole('button',{name:'Tạo & gửi tin nhắn'}));expect(await screen.findByRole('alert')).toBeTruthy();
  expect(screen.getByRole('dialog')).toBeTruthy();expect(screen.getByLabelText('Nội dung tin nhắn').value).toBe('Synthetic draft');expect(screen.getByRole('button',{name:'Hủy'}).disabled).toBe(false);
});
