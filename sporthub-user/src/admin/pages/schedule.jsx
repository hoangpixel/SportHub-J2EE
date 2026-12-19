import { PageHeader } from '@/components/shared';
import { ScheduleGrid } from '@/admin/components/schedule/schedule-grid';
import '@/components/shared/court-timeline.css';
import './schedule.css';

export default function SchedulePage() {
  return (
    <div className="venue-module venue-schedule-page">
      <PageHeader
        title="Lịch sân"
        description="Chọn cơ sở và ngày, rồi bấm vào khung giờ để mở phiếu đặt sân."
      />
      <ScheduleGrid />
    </div>
  );
}
