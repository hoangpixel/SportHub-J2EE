import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import {
  PlanEditor,
  PlatformSubscription,
  ContractChoice,
  useContractList,
  limitLabel,
  contractDate,
} from '@/admin/components/contract-forms';
import { useOwnerOperations } from '@/components/shared/owner-operations';
import SweetNotice from '@/components/shared/sweet-notice';
import CrudFormDialog, { ContractFormGroup } from '@/admin/components/contract-dialog';
import { useEffect, useRef, useState } from 'react';
import {
  InvoiceDetails,
  PayrollDetails,
  PayrollState,
  ReceivingAccount,
} from '@/admin/components/contract-payment-details';
import {
  Wallet,
  FileText,
  Layers,
  UsersRound,
  CalendarDays,
  ShieldCheck,
  Clock3,
  Building2,
  Banknote,
} from 'lucide-react';
import './contracts.css';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogDescription,
  DialogTrigger,
} from '@/components/ui/dialog';
import { showConfirmAlert } from '@/services/toast';
import { payrollDraft, payrollLocalTime } from '@/admin/components/payroll-draft.mjs';
import { Button } from '@/components/ui/button';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { PageHeader, StatusBadge, paymentStatusMeta } from '@/components/shared';
import api from '@/config/axiosClient';
import { getAuthClaims } from '@/services/authz';

const field = 'contract-input block w-full rounded-lg border bg-background p-2.5';
const instant = (value) => new Date(value + '+07:00').toISOString();
const valueOf = (event) => Object.fromEntries(new FormData(event.currentTarget));
const defaultStaffTerms = `1. Nhân viên chỉ vận hành cơ sở và sân được phân công trong thời hạn hợp đồng, theo quyền được cấp. Quyền truy cập không được chuyển giao.
2. Nhân viên chỉ liên hệ khách đã đặt sân tại cơ sở được phân công và dùng dữ liệu khách hàng cho công việc.
3. Lương, tiền tệ và thời hạn theo hợp đồng. Hai bên thống nhất ca làm, lịch trả lương và điều chỉnh trước khi ký.
4. Chủ sở hữu ghi nhận kỳ lương và thanh toán trên hệ thống. Hai bên đối chiếu số tiền còn nợ khi kết thúc hợp đồng.
5. Khi hợp đồng kết thúc, quyền vận hành bị thu hồi. Lịch sử hợp đồng và phiếu lương được lưu giữ.
6. Nhân viên đọc và đồng ý với điều khoản trước khi chấp nhận.`;

function Input({ name, label, type = 'text', ...props }) {
  return (
    <label className="contract-field">
      {label}
      <input name={name} type={type} required className={field} {...props} />
    </label>
  );
}

function Section({ title, action, children }) {
  return (
    <section className="contract-section">
      <div className="contract-section-heading">
        <div>
          <span className="contract-eyebrow">QUẢN LÝ HỢP ĐỒNG</span>
          <h2>{title}</h2>
        </div>
        <div className="contract-section-action">{action}</div>
      </div>
      <div className="contract-section-body">{children}</div>
    </section>
  );
}

function PayrollForm({ contract, periods, busy, error, onSubmit }) {
  const [selection, setSelection] = useState('');
  const now = Date.now();
  const monthly = payrollDraft(contract, periods, now);
  const today = payrollDraft(contract, periods, now, 'today');
  const final = payrollDraft(contract, periods, now, 'final');
  const mode = selection || (monthly ? 'monthly' : final ? 'final' : 'today');
  const draft = { monthly, today, final }[mode];
  const custom = mode === 'custom';
  const canConfirm = custom || Boolean(draft);

  return (
    <CrudFormDialog
      headerIcon={<Wallet size={22} />}
      description={`Chốt lương cho ${contract.staff_username}. Chỉ chọn khoảng thời gian nhân viên đã làm việc.`}
      title="Chốt kỳ lương"
      triggerVariant="default"
      busy={busy}
      error={error}
      className="grid gap-4 sm:grid-cols-2"
      onSubmit={onSubmit}
    >
      <ContractFormGroup title="Chọn kỳ chốt lương" />
      <label className="col-span-full">
        Kỳ lương
        <NativeSearchableSelect
          className={field}
          value={mode}
          onChange={(event) => setSelection(event.target.value)}
        >
          <option value="monthly">Tháng đã hoàn tất</option>
          <option value="today">Chốt đến hôm nay</option>
          {(final || mode === 'final') && <option value="final">Kỳ cuối hợp đồng</option>}
          <option value="custom">Tùy chỉnh kỳ</option>
        </NativeSearchableSelect>
      </label>
      <p className="col-span-full text-sm text-muted-foreground">
        {custom
          ? 'Nhập khoảng thời gian đã làm việc và hạn trả lương.'
          : draft
            ? 'Hạn trả được đặt sau cuối kỳ 5 ngày. Bạn có thể sửa số tiền và khoản điều chỉnh trước khi chốt.'
            : 'Không còn khoảng thời gian đủ điều kiện trong kỳ đã chọn. Hãy chọn kỳ khác hoặc tùy chỉnh.'}
      </p>
      {canConfirm && (
        <fieldset
          key={mode + (draft?.startAt ?? '')}
          disabled={busy}
          className="col-span-full grid gap-4 sm:grid-cols-2"
        >
          <Input
            name="startAt"
            label="Đầu kỳ (giờ Việt Nam)"
            type="datetime-local"
            step={1}
            readOnly={!custom}
            defaultValue={draft?.startAt}
          />
          <Input
            name="endAt"
            label="Cuối kỳ (giờ Việt Nam)"
            type="datetime-local"
            step={1}
            readOnly={!custom}
            defaultValue={draft?.endAt}
            max={payrollLocalTime(now)}
          />
          <Input
            name="dueAt"
            label="Hạn trả (giờ Việt Nam)"
            type="datetime-local"
            step={1}
            readOnly={!custom}
            defaultValue={draft?.dueAt}
          />
          <Input
            name="gross"
            label="Lương kỳ này"
            type="number"
            min={0}
            step="0.01"
            defaultValue={draft?.gross ?? contract.agreed_rate}
          />
          <Input name="adjustment" label="Điều chỉnh" type="number" step="0.01" defaultValue={0} />
        </fieldset>
      )}
      <div className="col-span-full flex justify-center pt-2">
        <Button type="submit" className="min-w-40" disabled={busy || !canConfirm}>
          Xác nhận chốt lương
        </Button>
      </div>
    </CrudFormDialog>
  );
}

export default function ContractsPage() {
  const { allowed } = useOwnerOperations();
  const { roles } = getAuthClaims({ mergeStoredUser: false });
  const admin = roles.includes('ROLE_ADMIN');
  const owner = !admin && roles.includes('ROLE_OWNER');
  const [data, setData] = useState({ plans: [], billing: [], staff: [], payroll: [] });
  const [busy, setBusy] = useState(false);
  const sending = useRef(false);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState(0);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    const refresh = () => setRevision((value) => value + 1);
    const timer = setInterval(refresh, 30000);
    window.addEventListener('focus', refresh);
    return () => {
      clearInterval(timer);
      window.removeEventListener('focus', refresh);
    };
  }, []);

  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    const get = (url) => api.get(url, { signal: request.signal }).then((response) => response.data);
    Promise.all([
      admin ? get('/admin/platform-plans') : owner ? get('/platform-plans') : [],
      admin ? get('/admin/platform-contracts') : owner ? get('/owner/billing') : [],
      owner ? get('/owner/staff-contracts') : admin ? [] : get('/staff/contracts'),
      owner ? get('/owner/payroll') : admin ? [] : get('/staff/payslips'),
    ])
      .then(([plans, billing, staff, payroll]) => {
        if (!request.signal.aborted) setData({ plans, billing, staff, payroll });
      })
      .catch((failure) => {
        if (!request.signal.aborted)
          setError(failure.response?.data?.message || 'Không tải được hợp đồng.');
      })
      .finally(() => {
        if (!request.signal.aborted) setLoading(false);
      });
    return () => request.abort();
  }, [admin, owner, revision]);

  async function run(url, body, method = 'post') {
    if (sending.current) return;
    sending.current = true;
    setBusy(true);
    setError('');
    try {
      await api[method](url, body);
      setRevision((previous) => previous + 1);
      window.dispatchEvent(new Event('owner-entitlement-changed'));
    } catch (failure) {
      setError(failure.response?.data?.message || 'Không lưu được thay đổi.');
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }

  const submit = (handler) => (event) => {
    event.preventDefault();
    handler(valueOf(event));
  };

  const staffList = useContractList(
    data.staff,
    (c) => [c.id, c.staff_username, c.owner_username].join(' '),
    undefined,
    (contract) => ['OFFERED', 'ACCEPTED', 'SCHEDULED', 'ACTIVE'].includes(contract.status),
  );
  const payrollList = useContractList(
    data.payroll,
    (p) => [p.id, p.staff_username, p.owner_username].join(' '),
    (p) => (p.overdue ? 'OVERDUE' : p.payment_status),
  );

  const platformContracts = Array.from(new Map(data.billing.map((c) => [c.id, c])).values());
  const unpaidInvoices = Array.from(
    new Map(
      data.billing
        .filter((i) => i.invoice_id != null && i.invoice_status === 'UNPAID')
        .map((i) => [i.invoice_id, i]),
    ).values(),
  );
  const metrics = admin
    ? [
        {
          label: 'Gói đang mở',
          value: data.plans.filter((p) => p.is_active).length,
          icon: Layers,
          tone: 'green',
        },
        {
          label: 'Yêu cầu chờ duyệt',
          value: platformContracts.filter((c) => c.status === 'PENDING_APPROVAL').length,
          icon: Clock3,
          tone: 'amber',
        },
        {
          label: 'Hóa đơn chưa thanh toán',
          value: unpaidInvoices.length,
          icon: Wallet,
          tone: 'blue',
        },
      ]
    : owner
      ? [
          {
            label: 'Hợp đồng đang hoạt động',
            value: data.staff.filter((c) => c.status === 'ACTIVE').length,
            icon: UsersRound,
            tone: 'green',
          },
          {
            label: 'Hóa đơn chưa thanh toán',
            value: unpaidInvoices.length,
            icon: Wallet,
            tone: 'blue',
          },
          {
            label: 'Kỳ lương còn cần trả',
            value: data.payroll.filter((p) => Number(p.remaining_amount) > 0).length,
            icon: Clock3,
            tone: 'amber',
          },
        ]
      : [
          { label: 'Hợp đồng của tôi', value: data.staff.length, icon: FileText, tone: 'green' },
          {
            label: 'Đề nghị chờ trả lời',
            value: data.staff.filter((c) => c.status === 'OFFERED').length,
            icon: Clock3,
            tone: 'amber',
          },
          { label: 'Phiếu lương', value: data.payroll.length, icon: Wallet, tone: 'blue' },
        ];
  return (
    <div className="contracts-page">
      <div className="contract-page-heading">
        <div className="contract-page-icon">
          <FileText size={27} />
        </div>
        <PageHeader
          title="Hợp đồng"
          description={
            admin
              ? 'Quản lý gói dịch vụ, xét duyệt hợp đồng và đối soát phí nền tảng.'
              : owner
                ? 'Theo dõi phí nền tảng, hợp đồng nhân viên và thanh toán lương.'
                : 'Theo dõi hợp đồng làm việc, phiếu lương và xác nhận tiền đã nhận.'
          }
        />
        <span className="contract-role">
          <ShieldCheck size={15} />
          {admin ? 'Quản trị viên' : owner ? 'Chủ sân' : 'Nhân viên'}
        </span>
      </div>
      <div className="contract-metrics">
        {metrics.map(({ label, value, icon: Icon, tone }) => (
          <div className="contract-metric" key={label}>
            <span className={`contract-metric-icon ${tone}`}>
              <Icon size={21} />
            </span>
            <div>
              <p>{label}</p>
              <strong>{loading ? '—' : value.toLocaleString('vi-VN')}</strong>
            </div>
          </div>
        ))}
      </div>
      {!owner && <ReceivingAccount />}
      {error && <SweetNotice>{error}</SweetNotice>}
      <Tabs
        defaultValue={admin ? 'plans' : owner ? 'platform' : 'staff'}
        className="space-y-2"
        onValueChange={() => setError('')}
      >
        <TabsList aria-label="Danh mục hợp đồng" className="contract-tabs">
          {admin && (
            <TabsTrigger value="plans" className="px-3 py-1.5">
              <Layers size={17} />
              Gói nền tảng
            </TabsTrigger>
          )}
          {(admin || owner) && (
            <TabsTrigger value="platform" className="px-3 py-1.5">
              <Building2 size={17} />
              {owner ? 'Phí nền tảng' : 'Hợp đồng nền tảng'}
            </TabsTrigger>
          )}
          {!admin && (
            <TabsTrigger value="staff" className="px-3 py-1.5">
              <UsersRound size={17} />
              {owner ? 'Hợp đồng nhân viên' : 'Hợp đồng của tôi'}
            </TabsTrigger>
          )}
          {!admin && (
            <TabsTrigger value="payroll" className="px-3 py-1.5">
              <Wallet size={17} />
              {owner ? 'Kỳ lương' : 'Phiếu lương'}
            </TabsTrigger>
          )}
        </TabsList>
        {admin && (
          <TabsContent value="plans">
            <Section
              title="Danh sách gói nền tảng"
              action={
                <PlanEditor
                  busy={busy}
                  error={error}
                  onSave={(v) => run('/admin/platform-plans', v)}
                />
              }
            >
              {loading && data.plans.length === 0 ? (
                <p role="status">Đang tải danh sách gói…</p>
              ) : data.plans.length === 0 ? (
                <p>Chưa có gói nền tảng.</p>
              ) : (
                <div className="contract-plans">
                  {data.plans.map((plan) => (
                    <article className="contract-plan-card" key={plan.id}>
                      <div className="contract-plan-top">
                        <span className="contract-plan-symbol">
                          <Layers size={23} />
                        </span>
                        <StatusBadge tone={plan.is_active ? 'success' : 'neutral'}>
                          {plan.is_active ? 'Đang mở' : 'Đã tắt'}
                        </StatusBadge>
                      </div>
                      <h3>{plan.name}</h3>
                      <p className="contract-plan-code">{plan.code}</p>
                      <div className="contract-plan-price">
                        {money(plan.fee_amount, plan.currency)}
                        <span> / {plan.billing_cycle === 'YEARLY' ? 'năm' : 'tháng'}</span>
                      </div>
                      <div className="contract-plan-limits">
                        <p>
                          <Building2 size={16} />
                          <span>Cơ sở tối đa</span>
                          <strong>{limitLabel(plan.max_venues)}</strong>
                        </p>
                        <p>
                          <UsersRound size={16} />
                          <span>Nhân viên tối đa</span>
                          <strong>{limitLabel(plan.max_staff)}</strong>
                        </p>
                      </div>
                      <div className="contract-plan-footer">
                        <span>Điều khoản v{plan.terms_version}</span>
                        <PlanEditor
                          key={plan.terms_hash}
                          plan={plan}
                          busy={busy}
                          error={error}
                          onSave={(v) => run('/admin/platform-plans/' + plan.id, v, 'put')}
                        />
                      </div>
                    </article>
                  ))}
                </div>
              )}
            </Section>
          </TabsContent>
        )}
        {(admin || owner) && (
          <TabsContent value="platform">
            <Section
              title="Hợp đồng và kỳ phí nền tảng"
              action={
                owner && (
                  <PlatformSubscription
                    plans={data.plans}
                    busy={busy}
                    error={error}
                    onSave={(v) => run('/owner/platform-contracts', v)}
                  />
                )
              }
            >
              {loading ? (
                <p role="status">Đang tải hợp đồng…</p>
              ) : (
                data.billing.length === 0 && <p>Chưa có hợp đồng.</p>
              )}
              {data.billing.length > 0 && (
                <PlatformContractList
                  rows={data.billing}
                  admin={admin}
                  busy={busy}
                  error={error}
                  run={run}
                  submit={submit}
                  revision={revision}
                />
              )}
            </Section>
          </TabsContent>
        )}
        {!admin && (
          <TabsContent value="staff">
            <Section
              title={owner ? 'Hợp đồng nhân viên' : 'Hợp đồng của tôi'}
              action={
                owner && (
                  <CrudFormDialog
                    headerIcon={<UsersRound size={22} />}
                    description="Chọn nhân viên và thống nhất mức lương, thời hạn, điều khoản trước khi gửi lời mời."
                    title="Mời nhân viên ký hợp đồng"
                    triggerVariant="default"
                    disabled={!allowed}
                    busy={busy}
                    error={error}
                    contentClassName="sm:max-w-3xl"
                    className="grid gap-x-3 gap-y-2 sm:grid-cols-2"
                    onSubmit={submit((v) =>
                      run('/owner/staff-contracts', {
                        ...v,
                        staffId: Number(v.staffId),
                        rate: Number(v.rate),
                        startAt: instant(v.startAt),
                        durationMonths: Number(v.durationMonths),
                      }),
                    )}
                  >
                    <ContractFormGroup title="Nhân viên & thời hạn làm việc" />
                    <div className="col-span-full">
                      <ContractChoice
                        name="staffId"
                        label="Nhân viên nhận lời mời"
                        url="/owner/contracts/staff-options"
                        disabled={!allowed}
                        className="grid items-end gap-x-3 gap-y-2 sm:grid-cols-2"
                      />
                    </div>
                    <Input name="startAt" label="Bắt đầu (giờ Việt Nam)" type="datetime-local" />
                    <Input
                      name="durationMonths"
                      label="Thời hạn hợp đồng (tháng)"
                      type="number"
                      min={1}
                      max={120}
                      step={1}
                      defaultValue={1}
                    />
                    <ContractFormGroup
                      title="Thỏa thuận lương"
                      description="Mức lương theo tháng, dùng để đề xuất khi chốt từng kỳ."
                    />
                    <Input name="rate" label="Lương theo tháng" type="number" min={0} step="0.01" />
                    <Input name="currency" label="Tiền tệ" defaultValue="VND" pattern="[A-Z]{3}" />
                    <ContractFormGroup title="Điều khoản làm việc" />
                    <label className="col-span-full space-y-1">
                      Điều khoản hợp đồng
                      <textarea
                        name="terms"
                        required
                        maxLength={2000}
                        rows={6}
                        defaultValue={defaultStaffTerms}
                        className={`${field} resize-y text-sm leading-relaxed`}
                      />
                      <span className="block text-xs text-muted-foreground">
                        Có thể sửa điều khoản trước khi gửi.
                      </span>
                    </label>
                    <div className="col-span-full flex w-full justify-center pt-2">
                      <Button type="submit" className="min-w-40" disabled={busy}>
                        Gửi hợp đồng
                      </Button>
                    </div>
                  </CrudFormDialog>
                )
              }
            >
              {data.staff.length === 0 && <p>Chưa có hợp đồng.</p>}
              {staffList.controls}
              {staffList.items.map((contract) => (
                <article className="contract-staff-card" key={contract.id}>
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="contract-person-icon">
                      <UsersRound size={20} />
                    </span>
                    <h3 className="contract-person-name">
                      {owner ? contract.staff_username : contract.owner_username}
                    </h3>
                    <ContractStatus status={contract.status} />
                  </div>
                  <div className="contract-employment-facts">
                    <p>
                      <Banknote size={17} />
                      <strong>{money(contract.agreed_rate, contract.currency)}</strong>
                      <span>/ tháng</span>
                    </p>
                    <p>
                      <CalendarDays size={17} />
                      <span>
                        {contractDate(contract.start_at)} – {contractDate(contract.end_at)}
                      </span>
                    </p>
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    <Dialog>
                      <DialogTrigger render={<Button variant="outline" />}>
                        Chi tiết hợp đồng
                      </DialogTrigger>
                      <DialogContent className="contract-detail-dialog max-h-[90dvh] overflow-y-auto sm:max-w-2xl">
                        <DialogHeader>
                          <DialogTitle>Hợp đồng nhân viên · {contract.staff_username}</DialogTitle>
                          <DialogDescription>
                            {contract.owner_username} · {contract.staff_username}
                          </DialogDescription>
                        </DialogHeader>
                        <ContractStatus status={contract.status} />
                        <dl className="contract-detail-facts grid gap-3 text-sm sm:grid-cols-2">
                          <div>Owner ký: {contractDate(contract.owner_signed_at)}</div>
                          <div>Staff ký: {contractDate(contract.staff_signed_at)}</div>
                          <div>Bắt đầu: {contractDate(contract.start_at)}</div>
                          <div>Kết thúc: {contractDate(contract.end_at)}</div>
                          <div>Chấm dứt: {contractDate(contract.terminated_at)}</div>
                          <div>Lương tháng: {money(contract.agreed_rate, contract.currency)}</div>
                        </dl>
                        <p className="whitespace-pre-wrap rounded-lg border p-3 text-sm">
                          {contract.terms}
                        </p>
                      </DialogContent>
                    </Dialog>
                    {!owner && contract.status === 'OFFERED' && (
                      <Button
                        disabled={busy}
                        onClick={() => run('/staff/contracts/' + contract.id + '/accept')}
                      >
                        Chấp nhận hợp đồng
                      </Button>
                    )}
                    {!owner && contract.status === 'OFFERED' && (
                      <Button
                        disabled={busy}
                        variant="outline"
                        onClick={() => run('/staff/contracts/' + contract.id + '/decline')}
                      >
                        Từ chối lời mời
                      </Button>
                    )}
                    {owner && contract.status === 'ACCEPTED' && (
                      <Button
                        disabled={busy || !allowed}
                        onClick={() => run('/owner/staff-contracts/' + contract.id + '/activate')}
                      >
                        Kích hoạt
                      </Button>
                    )}
                    {owner && contract.status === 'OFFERED' && (
                      <Button
                        disabled={busy}
                        variant="destructive"
                        onClick={async () => {
                          if (
                            await showConfirmAlert(
                              'Thu hồi lời mời ký hợp đồng #' + contract.id + '?',
                            )
                          ) {
                            run('/owner/staff-contracts/' + contract.id + '/withdraw');
                          }
                        }}
                      >
                        Thu hồi lời mời
                      </Button>
                    )}
                    {owner && ['ACTIVE', 'SCHEDULED', 'ACCEPTED'].includes(contract.status) && (
                      <Button
                        disabled={busy}
                        variant="destructive"
                        onClick={async () => {
                          const details = document.createElement('div');
                          const identity = document.createElement('strong');
                          identity.className =
                            'block rounded-lg bg-muted px-4 py-3 text-foreground';
                          identity.textContent = `Hợp đồng #${contract.id} · ${contract.staff_username}`;
                          const warning = document.createElement('p');
                          warning.className = 'mt-3 font-medium text-destructive';
                          warning.textContent = 'Quyền vận hành theo hợp đồng này sẽ bị thu hồi.';
                          details.append(identity, warning);
                          const confirmed = await showConfirmAlert(undefined, undefined, {
                            title: 'Kết thúc hợp đồng?',
                            html: details,
                            confirmButtonText: 'Kết thúc hợp đồng',
                            customClass: { confirmButton: 'swal2-danger-confirm' },
                            focusCancel: true,
                          });
                          if (confirmed)
                            await run('/owner/staff-contracts/' + contract.id + '/terminate');
                        }}
                      >
                        Kết thúc hợp đồng
                      </Button>
                    )}
                    {owner &&
                      contract.staff_signed_at &&
                      ['ACTIVE', 'ENDED', 'TERMINATED'].includes(contract.status) && (
                        <PayrollForm
                          contract={contract}
                          periods={data.payroll}
                          busy={busy}
                          error={error}
                          onSubmit={submit((v) =>
                            run('/owner/staff-contracts/' + contract.id + '/payroll', {
                              startAt: instant(v.startAt),
                              endAt: instant(v.endAt),
                              dueAt: instant(v.dueAt),
                              gross: v.gross,
                              adjustment: v.adjustment,
                            }),
                          )}
                        />
                      )}
                  </div>
                </article>
              ))}
              {staffList.pagination}
            </Section>
          </TabsContent>
        )}
        {!admin && (
          <TabsContent value="payroll">
            <Section title={owner ? 'Kỳ lương đã chốt' : 'Phiếu lương của tôi'}>
              {data.payroll.length === 0 && <p>Chưa có kỳ lương.</p>}
              {payrollList.controls}
              {payrollList.items.map((period) => (
                <article key={period.id} className="contract-payroll-card">
                  <h3 className="contract-payroll-person">
                    {owner ? period.staff_username : period.owner_username} · Kỳ lương
                  </h3>
                  <p className="text-sm text-muted-foreground">
                    {contractDate(period.period_start_at)} – {contractDate(period.period_end_at)}
                  </p>
                  <dl className="contract-payroll-amounts grid grid-cols-2 gap-3">
                    <div className="rounded-lg border bg-muted/50 px-3 py-2">
                      <dt className="text-xs text-muted-foreground">Thực nhận</dt>
                      <dd className="text-base font-semibold tabular-nums [overflow-wrap:anywhere]">
                        {money(period.net_amount, period.currency)}
                      </dd>
                    </div>
                    <div className="rounded-lg border border-emerald-600/25 bg-success/10 px-3 py-2">
                      <dt className="text-xs text-emerald-800 dark:text-emerald-300">
                        Owner ghi nhận trả
                      </dt>
                      <dd className="text-base font-semibold tabular-nums text-emerald-800 [overflow-wrap:anywhere] dark:text-emerald-300">
                        {money(period.paid_amount, period.currency)}
                      </dd>
                    </div>
                  </dl>
                  <div className="col-span-full flex flex-wrap items-center justify-between gap-3">
                    <p className="text-sm font-semibold">
                      Còn lại: {money(period.remaining_amount, period.currency)}{" · Hạn trả: "}
                      {contractDate(period.due_at)}
                    </p>
                    <PayrollState period={period} />
                    <PayrollDetails
                      id={period.id}
                      revision={revision}
                      label={period.staff_username}
                    />
                  </div>
                  {owner && Number(period.paid_amount) < Number(period.net_amount) && (
                    <CrudFormDialog
                      headerIcon={<Wallet size={22} />}
                      description={`Ghi nhận khoản đã chuyển cho ${period.staff_username}. Số dư kỳ lương: ${money(period.remaining_amount, period.currency)}.`}
                      title="Ghi nhận trả lương"
                      triggerVariant="default"
                      triggerClassName="justify-self-start"
                      triggerContent={
                        <>
                          <Wallet aria-hidden="true" />
                          Ghi nhận trả lương
                        </>
                      }
                      busy={busy}
                      error={error}
                      className="grid gap-4 sm:grid-cols-2"
                      onSubmit={submit((v) =>
                        run('/owner/payroll/' + period.id + '/payments', {
                          amount: v.amount,
                          currency: period.currency,
                          reference: v.reference,
                        }),
                      )}
                    >
                      <Input
                        name="amount"
                        label="Số tiền đã trả"
                        type="number"
                        min="0.01"
                        step="0.01"
                        max={period.remaining_amount}
                      />
                      <Input name="reference" label="Mã đối soát" maxLength={100} />
                      <div className="col-span-full flex w-full justify-center pt-2">
                        <Button type="submit" className="min-w-40" disabled={busy}>
                          Ghi nhận trả lương
                        </Button>
                      </div>
                    </CrudFormDialog>
                  )}
                </article>
              ))}
              {payrollList.pagination}
            </Section>
          </TabsContent>
        )}
      </Tabs>
    </div>
  );
}

const contractLabels = {
  ACCEPTED: 'Đã ký · Chờ chủ sân kích hoạt',
  PAST_DUE: 'Kỳ phí chưa có hiệu lực',
  ACTIVE: 'Đang hoạt động',
  PENDING_APPROVAL: 'Chờ duyệt',
  PENDING_PAYMENT: 'Chờ thanh toán',
  REJECTED: 'Đã từ chối',
  TERMINATED: 'Đã kết thúc',
  ENDED: 'Đã hết hạn',
  EXPIRED: 'Đã hết hạn',
  OFFERED: 'Chờ nhân viên ký',
  SCHEDULED: 'Chờ bắt đầu',
  DECLINED: 'Đã từ chối',
  WITHDRAWN: 'Đã thu hồi lời mời',
};
const contractStatusTones = {
  ACTIVE: 'success',
  ACCEPTED: 'info',
  PAST_DUE: 'warning',
  PENDING_APPROVAL: 'warning',
  PENDING_PAYMENT: 'warning',
  OFFERED: 'warning',
  SCHEDULED: 'info',
  REJECTED: 'destructive',
  DECLINED: 'destructive',
  WITHDRAWN: 'neutral',
  TERMINATED: 'neutral',
  ENDED: 'neutral',
  EXPIRED: 'neutral',
};
function ContractStatus({ status }) {
  return (
    <StatusBadge tone={contractStatusTones[status] || 'neutral'}>
      {contractLabels[status] || status}
    </StatusBadge>
  );
}
function InvoiceStatus({ status }) {
  const meta =
    paymentStatusMeta[status?.toLowerCase()] ||
    (['VOID', 'CANCELLED'].includes(status)
      ? { label: 'Đã hủy', tone: 'destructive' }
      : { label: status, tone: 'neutral' });
  return <StatusBadge tone={meta.tone}>{meta.label}</StatusBadge>;
}
const money = (amount, currency = 'VND') => {
  const value = Number(amount ?? 0).toLocaleString('vi-VN', { maximumFractionDigits: 2 });
  return value + ' ' + (!currency || currency === 'VND' ? '₫' : currency);
};

function PlatformContractList({ rows, admin, busy, error, run, submit, revision }) {
  const [expanded, setExpanded] = useState(null);
  const grouped = new Map();
  rows.forEach((row) => {
    if (!grouped.has(row.id)) grouped.set(row.id, { ...row, invoices: [] });
    const invoices = grouped.get(row.id).invoices;
    if (
      row.invoice_id != null &&
      !invoices.some((invoice) => invoice.invoice_id === row.invoice_id)
    )
      invoices.push(row);
  });
  const list = useContractList(Array.from(grouped.values()), (c) =>
    [c.id, c.owner_username, c.plan_name].join(' '),
  );
  const contracts = list.items;
  return (
    <div className="space-y-3">
      {list.controls}
      <div className="overflow-x-auto rounded-xl border">
        <table className="w-full text-left text-sm">
          <thead className="bg-muted/50 text-muted-foreground">
            <tr>
              <th className="px-4 py-3 font-medium">Hợp đồng</th>
              <th className="px-4 py-3 font-medium">Chủ sở hữu</th>
              <th className="px-4 py-3 font-medium">Gói dịch vụ</th>
              <th className="px-4 py-3 font-medium">Trạng thái</th>
              <th className="px-4 py-3 font-medium">Kỳ phí</th>
              <th className="px-4 py-3 text-right font-medium">Thao tác</th>
            </tr>
          </thead>
          <tbody>
            {contracts.map((contract) => (
              <Dialog
                key={contract.id}
                open={expanded === contract.id}
                onOpenChange={(open) => {
                  if (!busy) setExpanded(open ? contract.id : null);
                }}
              >
                <tr className="border-t hover:bg-muted/20">
                  <td className="px-4 py-3">
                    <strong className="font-bold text-foreground">{contract.plan_name}</strong>
                    <span className="block text-xs text-muted-foreground">
                      {contractDate(contract.term_start_at)} – {contractDate(contract.term_end_at)}
                    </span>
                  </td>
                  <td className="px-4 py-3">{contract.owner_username}</td>
                  <td className="px-4 py-3">{contract.plan_name}</td>
                  <td className="px-4 py-3">
                    <ContractStatus status={contract.status} />
                  </td>
                  <td className="px-4 py-3">
                    <span className="whitespace-nowrap">{contract.invoices.length} kỳ</span>
                    {contract.invoices.some((invoice) => invoice.invoice_status === 'UNPAID') && (
                      <div className="mt-1">
                        <StatusBadge tone="warning">Có kỳ chưa thanh toán</StatusBadge>
                      </div>
                    )}
                  </td>
                  <td className="px-4 py-3 text-right">
                    <DialogTrigger render={<Button size="sm" variant="outline" />}>
                      Chi tiết
                    </DialogTrigger>
                  </td>
                </tr>
                <DialogContent
                  className="contract-detail-dialog max-h-[90dvh] overflow-y-auto sm:max-w-3xl"
                  showCloseButton={!busy}
                >
                  <DialogHeader>
                    <DialogTitle>
                      {"Chi tiết hợp đồng "}
                      <strong className="font-bold text-foreground">{contract.plan_name}</strong>
                      <span className="block text-xs text-muted-foreground">
                        {contractDate(contract.term_start_at)}{" – "}
                        {contractDate(contract.term_end_at)}
                      </span>
                    </DialogTitle>
                    <DialogDescription>
                      {contract.owner_username} · {contract.plan_name}
                    </DialogDescription>
                  </DialogHeader>
                  <div>
                    <ContractStatus status={contract.status} />
                  </div>
                  <dl className="contract-detail-facts grid gap-3 rounded-lg border p-3 text-sm sm:grid-cols-2">
                    <div>Bắt đầu: {contractDate(contract.term_start_at)}</div>
                    <div>Kết thúc: {contractDate(contract.term_end_at)}</div>
                    <div>Owner chấp nhận: {contractDate(contract.owner_accepted_at)}</div>
                    <div>
                      Admin duyệt: {contractDate(contract.admin_approved_at)}
                      {contract.approved_by_username ? ' · ' + contract.approved_by_username : ''}
                    </div>
                    <div>
                      Mức phí đã ký: {money(contract.agreed_fee, contract.currency)}{" / "}
                      {contract.billing_cycle === 'YEARLY' ? 'năm' : 'tháng'}
                    </div>
                    <div>
                      Hạn mức: {limitLabel(contract.max_venues)}{" cơ sở · "}
                      {limitLabel(contract.max_staff)} Staff
                    </div>
                  </dl>
                  {contract.terms_snapshot ? (
                    <div className="space-y-2">
                      <p className="text-sm font-semibold">
                        Điều khoản đã ký · phiên bản {contract.terms_version}
                      </p>
                      <p className="text-xs text-muted-foreground">
                        Chấp nhận lúc {contractDate(contract.terms_accepted_at)}
                      </p>
                      <div className="max-h-48 overflow-auto whitespace-pre-wrap rounded-lg border p-3 text-sm">
                        {contract.terms_snapshot}
                      </div>
                    </div>
                  ) : (
                    <p className="text-sm text-muted-foreground">
                      Hợp đồng cũ chưa lưu bản điều khoản điện tử; hệ thống giữ nguyên lịch sử hiện
                      có.
                    </p>
                  )}
                  <div className="space-y-4">
                    {admin && (
                      <div className="flex flex-wrap gap-2">
                        {contract.status === 'PENDING_APPROVAL' && (
                          <>
                            <Button
                              size="sm"
                              disabled={busy}
                              onClick={() =>
                                run('/admin/platform-contracts/' + contract.id + '/approve')
                              }
                            >
                              Duyệt hợp đồng
                            </Button>
                            <Button
                              size="sm"
                              disabled={busy}
                              variant="outline"
                              onClick={() =>
                                run('/admin/platform-contracts/' + contract.id + '/reject')
                              }
                            >
                              Từ chối
                            </Button>
                          </>
                        )}
                        {(contract.stored_status || contract.status) === 'ACTIVE' && (
                          <Button
                            size="sm"
                            disabled={busy}
                            variant="outline"
                            onClick={() =>
                              run('/admin/platform-contracts/' + contract.id + '/invoices')
                            }
                          >
                            Tạo kỳ phí tiếp theo
                          </Button>
                        )}
                        {['PENDING_PAYMENT', 'ACTIVE'].includes(
                          contract.stored_status || contract.status,
                        ) && (
                          <Button
                            size="sm"
                            disabled={busy}
                            variant="destructive"
                            onClick={async () => {
                              if (
                                await showConfirmAlert(
                                  'Kết thúc hợp đồng #' +
                                    contract.id +
                                    ' của ' +
                                    contract.owner_username +
                                    '?',
                                )
                              )
                                run('/admin/platform-contracts/' + contract.id + '/terminate');
                            }}
                          >
                            Kết thúc hợp đồng
                          </Button>
                        )}
                        {Number(contract.can_delete) === 1 && (
                          <Button
                            size="sm"
                            disabled={busy}
                            variant="destructive"
                            onClick={async () => {
                              if (
                                await showConfirmAlert(
                                  'Xóa vĩnh viễn hợp đồng #' +
                                    contract.id +
                                    ' của ' +
                                    contract.owner_username +
                                    ' và các kỳ phí chưa thanh toán? Thao tác này không thể hoàn tác.',
                                )
                              ) {
                                run(
                                  '/admin/platform-contracts/' + contract.id,
                                  undefined,
                                  'delete',
                                );
                              }
                            }}
                          >
                            Xóa hợp đồng
                          </Button>
                        )}
                      </div>
                    )}
                    {!contract.invoices.length ? (
                      <p className="text-muted-foreground">Chưa có kỳ phí.</p>
                    ) : (
                      <div className="divide-y rounded-lg border bg-background">
                        {contract.invoices.map((invoice) => (
                          <div
                            key={invoice.invoice_id}
                            className="flex flex-wrap items-center justify-between gap-3 px-4 py-3"
                          >
                            <div className="space-y-1">
                              <div>
                                <span className="font-medium">
                                  Phí nền tảng · {contract.plan_name}
                                </span>
                                <span className="ml-3">
                                  {money(invoice.amount_due, invoice.currency)}
                                </span>
                              </div>
                              <p className="text-xs text-muted-foreground">
                                Kỳ: {contractDate(invoice.period_start_at)}{" – "}
                                {contractDate(invoice.period_end_at)}
                              </p>
                              {invoice.verified_at && (
                                <p className="text-xs text-muted-foreground">
                                  Xác nhận: {contractDate(invoice.verified_at)}{" · "}
                                  {invoice.verified_by_username || 'Admin'}{" · Mã đối soát: "}
                                  {invoice.provider_ref}
                                </p>
                              )}
                            </div>
                            <div className="flex flex-wrap items-center gap-3">
                              <InvoiceStatus status={invoice.invoice_status} />
                              <InvoiceDetails
                                id={invoice.invoice_id}
                                owner={!admin}
                                revision={revision}
                                label={contract.plan_name}
                              />
                              {admin && invoice.invoice_status === 'UNPAID' && (
                                <CrudFormDialog
                                  headerIcon={<ShieldCheck size={22} />}
                                  description={`Gói ${contract.plan_name} · ${contract.owner_username} · ${money(invoice.amount_due, invoice.currency)}. Đối chiếu giao dịch ngân hàng trước khi xác nhận.`}
                                  title="Đối soát phí nền tảng"
                                  triggerVariant="default"
                                  busy={busy}
                                  error={error}
                                  className="grid gap-3"
                                  onSubmit={submit((v) =>
                                    run(
                                      '/admin/platform-invoices/' + invoice.invoice_id + '/verify',
                                      {
                                        amount: v.amount,
                                        currency: invoice.currency,
                                        reference: v.reference,
                                        invoiceReference: v.invoiceReference,
                                      },
                                    ),
                                  )}
                                >
                                  <Input
                                    name="amount"
                                    label="Số tiền đã nhận"
                                    type="number"
                                    min={0}
                                    step="0.01"
                                    defaultValue={invoice.amount_due}
                                  />
                                  <Input
                                    name="invoiceReference"
                                    label="Mã nội dung chuyển khoản trên hóa đơn"
                                    defaultValue={invoice.transfer_reference}
                                    maxLength={40}
                                  />
                                  <Input
                                    name="reference"
                                    label="Mã giao dịch ngân hàng đã nhận"
                                    maxLength={100}
                                  />
                                  <div className="col-span-full flex w-full justify-center pt-2">
                                    <Button type="submit" className="min-w-40" disabled={busy}>
                                      Xác nhận tiền đã nhận
                                    </Button>
                                  </div>
                                </CrudFormDialog>
                              )}
                            </div>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                  <div className="flex justify-end">
                    <Button variant="outline" disabled={busy} onClick={() => setExpanded(null)}>
                      Đóng
                    </Button>
                  </div>
                </DialogContent>
              </Dialog>
            ))}
          </tbody>
        </table>
      </div>
      {list.pagination}
    </div>
  );
}
