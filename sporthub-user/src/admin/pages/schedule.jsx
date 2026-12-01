import { PageHeader } from '@/components/shared';
import { ScheduleGrid } from '@/admin/components/schedule/schedule-grid';
import './schedule.css';

export default function SchedulePage() {
  return <div className="venue-module venue-schedule-page">
    <PageHeader title="Lịch sân" description="Bảng lịch sân × khung giờ · chọn cơ sở và ngày để xem lịch hoạt động, bấm vào ô để cấu hình bảng giá." />
    <ScheduleGrid />
  </div>;
}
