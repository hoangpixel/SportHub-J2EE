import { Card, CardContent } from '@/components/ui/card';
import { Badge } from '@/components/ui/badge';
import { useState } from 'react';
import { Button } from '@/components/ui/button';
import {
  CompletionActions,
  CompletionConfirmation,
  PreviewKpiSummary,
} from './season-finalization-preview';

export default function SeasonUnavailable() {
  const [confirmation, setConfirmation] = useState(false);
  return (
    <section className="space-y-6" aria-label="Thiết kế đối soát và hoàn tất mùa">
      <p role="status" className="rounded-xl border bg-amber-500/5 p-4 text-sm">
        Giao diện .NET đã được chuyển. Java chưa có catalog/detail/readiness và chưa được phép bật
        runtime; không có dữ liệu mùa, fingerprint hoặc quyền chốt được xác nhận.
      </p>
      <Card>
        <CardContent className="space-y-5">
          <div className="space-y-2 min-w-0 [overflow-wrap:anywhere]">
            <p className="text-sm text-muted-foreground">Môn và số mùa — chưa có dữ liệu máy chủ</p>
            <h2 className="text-xl font-bold">Chi tiết mùa giải</h2>
            <Badge variant="outline">Chưa xác định trạng thái</Badge>
          </div>
          <dl className="grid gap-3 text-sm sm:grid-cols-2">
            {['Phiên bản dữ liệu', 'Bằng chứng kích hoạt mùa', 'Đã chốt lúc', 'Đã hủy lúc'].map(
              (label) => (
                <div key={label}>
                  <dt className="text-muted-foreground">{label}</dt>
                  <dd className="font-medium">Chưa xác định</dd>
                </div>
              ),
            )}
          </dl>
          <p className="rounded-xl bg-muted p-4 text-sm">
            Chưa có dữ liệu và runtime được phê duyệt. Không có thay đổi trạng thái hay Elo.
          </p>
          <div className="flex flex-wrap gap-3">
            {['Kích hoạt mùa', 'Ngừng nhận trận xếp hạng mới', 'Hủy mùa rỗng'].map((label) => (
              <Button key={label} disabled variant="outline">
                {label}
              </Button>
            ))}
          </div>
          <details className="rounded-xl border p-4">
            <summary className="cursor-pointer font-semibold focus-visible:outline-2 focus-visible:outline-ring">
              Lịch sử thao tác
            </summary>
            <div className="overflow-x-auto">
              <table className="w-full text-left text-sm">
                <caption className="py-3 text-left font-semibold">
                  Lịch sử chuyển trạng thái
                </caption>
                <thead>
                  <tr className="border-b">
                    {[
                      'Nguồn / Người thực hiện',
                      'Chuyển trạng thái',
                      'Phiên bản dữ liệu',
                      'Thời điểm địa phương',
                    ].map((x) => (
                      <th className="p-2" key={x}>
                        {x}
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  <tr>
                    <td className="p-3 text-muted-foreground" colSpan={4}>
                      Java chưa có API lịch sử mùa; không tạo dòng lịch sử mẫu.
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </details>
        </CardContent>
      </Card>
      <CompletionActions data={{}} sportName="Chưa có môn/mùa từ máy chủ" />
      <PreviewKpiSummary />
      <div className="overflow-x-auto rounded-xl border">
        <table className="w-full min-w-[850px] text-left text-sm">
          <caption className="p-4 text-left font-semibold">
            Xếp hạng dự kiến cuối mùa — chưa có dữ liệu Java
          </caption>
          <thead>
            <tr className="border-b">
              {[
                'Hạng',
                'Người chơi',
                'Bậc cuối mùa',
                'Elo cuối mùa',
                'Elo sau giảm 50%',
                'Trận',
                'Thắng',
                'Thua',
                'Hòa',
              ].map((x) => (
                <th className="p-3 whitespace-nowrap" key={x}>
                  {x}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            <tr>
              <td colSpan={9} className="p-5 text-muted-foreground">
                Chưa có snapshot dự kiến từ máy chủ. Không tính reset trên trình duyệt.
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <Button variant="outline" onClick={() => setConfirmation(true)}>
        Xem giao diện xác nhận (không gửi)
      </Button>
      <CompletionConfirmation
        id="—"
        confirm={confirmation ? { name: null, body: null } : null}
        typed=""
        busy={false}
        onTyped={() => {}}
        onCancel={() => setConfirmation(false)}
        onSubmit={() => {}}
        onOpenChange={setConfirmation}
      />
    </section>
  );
}
