import { useState } from 'react';
import { Link } from 'react-router-dom';
import { CheckCircle2, Search, X } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { RecurringGroups } from '@/components/shared/recurring-groups';
import { RecurringRequests } from '@/components/shared/recurring-requests';

export function RecurringHistory({ showRequests, submittedId, reviewed }) {
  const [search, setSearch] = useState('');
  const [keyword, setKeyword] = useState('');
  return (
    <div className="space-y-4">
      <nav aria-label="Mục lịch đặt cố định" className="flex flex-wrap gap-x-5 gap-y-2 border-b">
        <Link
          to="/my-bookings?tab=recurring"
          aria-current={!showRequests ? 'page' : undefined}
          className="border-b-2 border-transparent px-1 pb-2 text-sm font-semibold text-muted-foreground hover:text-foreground aria-[current=page]:border-primary aria-[current=page]:text-foreground"
        >
          Nhóm đã đặt
        </Link>
        <Link
          to="/my-bookings?tab=recurring&view=requests"
          aria-current={showRequests ? 'page' : undefined}
          className="border-b-2 border-transparent px-1 pb-2 text-sm font-semibold text-muted-foreground hover:text-foreground aria-[current=page]:border-primary aria-[current=page]:text-foreground"
        >
          Yêu cầu và đề nghị
        </Link>
      </nav>
      {showRequests && submittedId && (
        <div
          role="status"
          className="flex items-start gap-3 rounded-xl border border-success/25 bg-success/10 p-4 text-sm text-success-ink"
        >
          <CheckCircle2 size={19} className="mt-0.5 shrink-0" aria-hidden="true" />
          <div className="grid gap-1">
            <strong>
              Đã gửi yêu cầu đặt sân cố định{Number.isInteger(submittedId) && ' #' + submittedId}.
            </strong>
            <p>
              Bạn có thể xem phản hồi của chủ sân tại đây. Việc gửi yêu cầu chưa giữ chỗ và chưa thu
              tiền.
            </p>
          </div>
        </div>
      )}
      <form
        className="mb-filter mb-recurring-filter"
        aria-label="Tìm lịch đặt cố định"
        role="search"
        onSubmit={(event) => {
          event.preventDefault();
          setKeyword(search.trim());
        }}
      >
        <label className="mb-search">
          <span>{showRequests ? 'Tìm yêu cầu đặt sân' : 'Tìm nhóm đặt sân cố định'}</span>
          <div>
            <Search size={17} aria-hidden="true" />
            <input
              type="search"
              maxLength={100}
              placeholder={
                showRequests ? 'Mã yêu cầu, tên sân hoặc cơ sở…' : 'Mã nhóm, tên sân hoặc cơ sở…'
              }
              value={search}
              onChange={(event) => setSearch(event.target.value)}
            />
          </div>
        </label>
        <div className="flex flex-wrap items-center gap-2">
          <Button type="submit" variant="outline">
            Tìm kiếm
          </Button>
          {(search || keyword) && (
            <Button
              type="button"
              variant="ghost"
              onClick={() => {
                setSearch('');
                setKeyword('');
              }}
            >
              <X size={16} aria-hidden="true" /> Xóa tìm kiếm
            </Button>
          )}
        </div>
      </form>
      {showRequests ? (
        <RecurringRequests key={keyword} keyword={keyword} />
      ) : (
        <RecurringGroups key={keyword} keyword={keyword} reviewed={reviewed} />
      )}
    </div>
  );
}
