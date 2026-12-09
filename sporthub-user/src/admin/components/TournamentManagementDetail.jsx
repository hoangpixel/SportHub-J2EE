import { getAuthClaims, hasPermission } from '@/services/authz';
import './tournament-management-detail.css';
import { useCallback, useEffect, useId, useRef, useState, createElement } from 'react';
import { createTournamentDetailReads, TournamentDetailReads } from '@/services/tournamentDetailReads';
import {
  CalendarDays,
  Clock3,
  MapPin,
  Users,
  LayoutDashboard,
  ClipboardList,
  GitBranch,
  BarChart3,
  Swords,
  ArrowUpRight,
} from 'lucide-react';
import TournamentOperationsPanel from './TournamentOperationsPanel';
import TournamentFormatOptions from './TournamentFormatOptions';
import RegistrationWorkflowV2 from './RegistrationWorkflowV2';
import TournamentStartPanel from './TournamentStartPanel';
import TournamentCompetitionSummary from './TournamentCompetitionSummary';
import TournamentResultsView from '@/components/tournaments/TournamentResultsView';
import { Button } from '@/components/ui/button';
import { supportedCounts, formatOptions } from '@/services/tournamentFormats';
import { TournamentStatus, dateRange } from './TournamentManagementCards';
function Section({ title, icon: Icon, children }) {
  return (
    <section className="tmd-section">
      <h3 className="tmd-section-title">
        <Icon aria-hidden="true" className="size-4 text-primary" />
        {title}
      </h3>
      {children}
    </section>
  );
}
function Stat({ label, value }) {
  return (
    <div className="tmd-stat">
      <dt className="text-xs text-muted-foreground">{label}</dt>
      <dd className="mt-1 break-words text-xl font-semibold tabular-nums">{value ?? 'Chưa tải'}</dd>
    </div>
  );
}
const tabs = [
  ['overview', 'Tổng quan', LayoutDashboard],
  ['registration', 'Đăng ký & duyệt đội', ClipboardList],
  ['format', 'Thể thức & lịch đấu', GitBranch],
  ['results', 'Kết quả & bảng điểm', BarChart3],
];
export default function TournamentManagementDetail({ row: initialRow, statusNames, onBusyChange, onMutation }) {
  const [reads] = useState(createTournamentDetailReads);
  const [revision, setRevision] = useState(0);
  useEffect(() => () => reads.invalidate(), [reads]);
  const refreshCompetition = useCallback(() => {
    reads.invalidateCompetition();
    setRevision((n) => n + 1);
    onMutation?.();
  }, [reads, onMutation]);
  const [operationPatch, setOperationPatch] = useState({});
  const row = { ...initialRow, ...operationPatch };
  const [selectedTab, setTab] = useState(
      row.status === 'ONGOING' || row.status === 'COMPLETED' ? 'format' : 'overview',
    ),
    [visited, setVisited] = useState(() => ({ [selectedTab]: true })),
    [inventory, setInventory] = useState(null);
  const canManage =
    getAuthClaims({ mergeStoredUser: false }).permissions?.includes('MANAGE_TOURNAMENTS') === true;
  const visibleTabs = tabs.filter(([id]) => id !== 'registration' || canManage);
  const tab = visibleTabs.some(([id]) => id === selectedTab) ? selectedTab : visibleTabs[0][0];
  const chosen = useRef(false),
    defaultsApplied = useRef(false),
    buttons = useRef([]),
    prefix = useId();
  const receive = useCallback(
    (value) => {
      setInventory(value);
      if (!defaultsApplied.current) {
        defaultsApplied.current = true;
        if (!chosen.current && row.status === 'UPCOMING' && BigInt(value.pending) > 0n)
          setTab('registration');
      }
    },
    [row.status],
  );
  function select(id) {
    chosen.current = true;
    setTab(id);
    setVisited((old) => ({ ...old, [id]: true }));
  }
  function navigate(event, index) {
    let next;
    if (event.key === 'ArrowRight') next = (index + 1) % visibleTabs.length;
    else if (event.key === 'ArrowLeft')
      next = (index + visibleTabs.length - 1) % visibleTabs.length;
    else if (event.key === 'Home') next = 0;
    else if (event.key === 'End') next = visibleTabs.length - 1;
    else return;
    event.preventDefault();
    select(visibleTabs[next][0]);
    buttons.current[next]?.focus();
  }
  const summary =
    canManage && inventory
      ? {
          total: String(
            BigInt(inventory.pending) + BigInt(inventory.approved) + BigInt(inventory.rejected),
          ),
          pending: inventory.pending,
          approved: inventory.approved + '/' + inventory.maximum,
          rejected: inventory.rejected,
        }
      : null;
  return (
    <TournamentDetailReads.Provider value={reads}>
    <div className="tmd min-w-0 space-y-5">
      <div className="tmd-action-bar">
        <span className="tmd-action-icon" aria-hidden="true">
          <Swords size={22} />
        </span>
        <div>
          <strong>
            {row.status === 'CANCELLED' ? 'Giải đấu đã dừng' : 'Sẵn sàng điều hành trên sân'}
          </strong>
          <p>
            {row.status === 'CANCELLED'
              ? 'Các trận chưa bắt đầu đã dừng theo giải. Bạn vẫn có thể xem lịch sử và kết quả.'
              : 'Duyệt đội và sinh nhánh tại đây. Xếp sân, chọn cầu thủ và ghi tỷ số ở trang trận đấu.'}
          </p>
        </div>
        {hasPermission(['VIEW_MATCHES', 'MANAGE_MATCHES']) && (
          <a className="tmd-operate-link" href={'/admin/matches?tournamentId=' + row.id}>
            <span>Điều hành trận đấu</span>
            <ArrowUpRight size={17} aria-hidden="true" />
          </a>
        )}
      </div>
      <TournamentOperationsPanel
        row={row}
        onChanged={setOperationPatch}
        onMutation={refreshCompetition}
        onBusyChange={onBusyChange}
      />
      <div role="tablist" aria-label="Quản lý giải đấu" className="tmd-tabs">
        {visibleTabs.map(([id, label, Icon], index) => (
          <button
            key={id}
            ref={(node) => (buttons.current[index] = node)}
            id={prefix + '-' + id}
            type="button"
            role="tab"
            aria-selected={tab === id}
            aria-controls={prefix + '-panel-' + id}
            tabIndex={tab === id ? 0 : -1}
            onKeyDown={(e) => navigate(e, index)}
            onClick={() => select(id)}
            className={
              'min-w-0 rounded-lg px-3 py-3 text-xs font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-ring sm:text-sm ' +
              (tab === id
                ? 'bg-background text-primary shadow-sm'
                : 'text-muted-foreground hover:bg-background/60')
            }
          >
            {createElement(Icon, { size: 16, 'aria-hidden': true })}
            <span>{label}</span>
          </button>
        ))}
      </div>
      <section
        role="tabpanel"
        id={prefix + '-panel-overview'}
        aria-labelledby={prefix + '-overview'}
        hidden={tab !== 'overview'}
        className="tmd-tabpanel min-w-0 space-y-4"
      >
        <section className="tmd-description">
          <div className="flex flex-wrap items-start justify-between gap-2">
            <div>
              <p className="text-xs font-medium text-primary">{row.sportName}</p>
              <h2 className="mt-1 break-words text-xl font-semibold">Thông tin giải đấu</h2>
            </div>
            <TournamentStatus value={row.status} names={statusNames} />
          </div>
          <p className="mt-3 whitespace-pre-wrap break-words text-sm text-muted-foreground">
            {row.description || 'Chưa có mô tả'}
          </p>
        </section>
        {canManage && (
          <dl className="tmd-stat-grid">
            <Stat label="Tổng số đăng ký" value={summary?.total} />
            <Stat label="Chờ duyệt" value={summary?.pending} />
            <Stat label="Đã duyệt / sức chứa" value={summary?.approved} />
            <Stat label="Bị từ chối" value={summary?.rejected} />
          </dl>
        )}
        {canManage && !inventory && (
          <p className="text-xs text-muted-foreground">
            Thống kê đăng ký chỉ hiển thị sau khi máy chủ xác nhận; không suy từ số đội chính thức.
          </p>
        )}
        <div className="tmd-info-grid">
          <Section title="Lịch trình" icon={CalendarDays}>
            <dl className="grid gap-3 text-sm">
              <div>
                <dt>Thời gian đăng ký</dt>
                <dd>{dateRange(row.registrationStart, row.registrationEnd)}</dd>
              </div>
              <div>
                <dt>Thời gian thi đấu</dt>
                <dd>{dateRange(row.startDate, row.endDate)}</dd>
              </div>
            </dl>
          </Section>
          <Section title="Địa điểm" icon={MapPin}>
            <dl className="grid gap-3 text-sm">
              <div>
                <dt>Cơ sở tổ chức</dt>
                <dd className="break-words">{row.location?.venueName || 'Chưa chọn cơ sở'}</dd>
              </div>
              <div>
                <dt>Sân mặc định</dt>
                <dd>{row.location?.defaultCourtName || 'Chưa được cấu hình'}</dd>
              </div>
            </dl>
            <p className="text-xs text-muted-foreground">
              Sân mặc định không thay thế việc đặt lịch và kiểm tra khả dụng cho từng trận.
            </p>
          </Section>
        </div>
        <Section title="Sức chứa" icon={Users}>
          <dl className="grid grid-cols-2 gap-3 sm:grid-cols-3">
            <Stat label="Số đội tối đa" value={row.maxTeams} />
            <Stat label="Vận động viên tối thiểu mỗi đội" value={row.minPlayersPerTeam ?? 1} />
            <Stat label="Vận động viên tối đa mỗi đội" value={row.maxPlayersPerTeam ?? 100} />
          </dl>
        </Section>
        {row.ranked && (row.minRatingPoints != null || row.maxRatingPoints != null) && (
          <p className="rounded-lg border p-3 text-sm">
            Điểm Rank của từng cầu thủ: {row.minRatingPoints ?? 'Không giới hạn dưới'}{" – "}
            {row.maxRatingPoints ?? 'Không giới hạn trên'}.
          </p>
        )}
        <Section title="Cấu hình thi đấu" icon={Clock3}>
          <dl className="grid grid-cols-2 gap-3 text-sm">
            <div>
              <dt>Thời lượng trận đã lưu</dt>
              <dd>{row.matchDurationMinutes ?? '—'} phút/trận</dd>
            </div>
            <div>
              <dt>Nghỉ giữa trận</dt>
              <dd>{row.breakDurationMinutes} phút</dd>
            </div>
            <div>
              <dt>Phân loại</dt>
              <dd>{row.ranked ? 'Xếp hạng' : 'Phong trào'}</dd>
            </div>
            <div>
              <dt>Trận đã tạo</dt>
              <dd>{row.matches}</dd>
            </div>
          </dl>
        </Section>
        {row.cancellationReason && (
          <p className="tmd-cancellation">Lý do hủy: {row.cancellationReason}</p>
        )}
      </section>
      {canManage && (
        <section
          role="tabpanel"
          id={prefix + '-panel-registration'}
          aria-labelledby={prefix + '-registration'}
          hidden={tab !== 'registration'}
        >
          {(visited.overview || visited.registration || tab === 'registration') && <RegistrationWorkflowV2
            tournamentId={row.id}
            sportName={row.sportName}
            onInventory={receive}
            onMutation={refreshCompetition}
            onBusyChange={onBusyChange}
          />}
        </section>
      )}
      <section
        role="tabpanel"
        id={prefix + '-panel-format'}
        aria-labelledby={prefix + '-format'}
        hidden={tab !== 'format'}
        className="tmd-tabpanel space-y-4"
      >
        {(visited.format || tab === 'format') && (
          <>
            <p className="text-sm text-muted-foreground">
              Cấu hình dưới đây theo số đội đã duyệt hiện tại khi được hỗ trợ. Cấu trúc đã lưu chỉ
              lấy từ máy chủ; không tự tạo trận.
            </p>
            {row.options && (
              <TournamentFormatOptions
                options={formatOptions(row.options, row.maxTeams)}
                maxTeams={row.maxTeams}
                actualCount={
                  supportedCounts.includes(Number(inventory?.approved ?? row.approvedTeams))
                    ? Number(inventory?.approved ?? row.approvedTeams)
                    : null
                }
                readOnly
              />
            )}
            {canManage ? (
              <TournamentStartPanel row={row} revision={revision} onStarted={refreshCompetition} />
            ) : (
              <TournamentResultsView tournament={row} />
            )}
          </>
        )}
      </section>
      <section
        role="tabpanel"
        id={prefix + '-panel-results'}
        aria-labelledby={prefix + '-results'}
        hidden={tab !== 'results'}
      >
        {visited.results && (
          <TournamentResultsView
            key={revision}
            tournament={row}
            showStructureSources={canManage}
            fallback={hasPermission(['VIEW_MATCHES', 'MANAGE_MATCHES']) && (
              <TournamentCompetitionSummary tournamentId={row.id} />
            )}
          />
        )}
      </section>
    </div>
    </TournamentDetailReads.Provider>
  );
}
