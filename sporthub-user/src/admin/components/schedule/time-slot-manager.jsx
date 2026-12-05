import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import SweetNotice from '@/components/shared/sweet-notice';
import CrudFormDialog from '@/components/shared/crud-form-dialog';
import { showConfirmAlert } from '@/services/toast';
import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Card, CardContent } from '@/components/ui/card';
import {
  courtError,
  getManagedTimeSlots,
  createTimeSlot,
  updateTimeSlot,
  deactivateTimeSlot,
  generateStandardTimeSlots,
} from '@/services/courtService';

const emptyForm = { startTime: '06:00', endTime: '07:00', status: 'ACTIVE' };

export function TimeSlotManager({ onChanged, expanded = false }) {
  const [slots, setSlots] = useState([]);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [revision, setRevision] = useState(0);
  const [editing, setEditing] = useState(null);
  const [form, setForm] = useState(emptyForm);
  const [filter, setFilter] = useState('ACTIVE');
  const busy = useRef(false);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    getManagedTimeSlots(controller.signal)
      .then(({ data }) => {
        if (!controller.signal.aborted) setSlots(data);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError(courtError(failure));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [revision]);

  const act = async (action, message) => {
    if (busy.current) return;
    busy.current = true;
    setSaving(true);
    setError('');
    setNotice('');
    try {
      const response = await action();
      setNotice(typeof message === 'function' ? message(response.data) : message);
      setEditing(null);
      setForm(emptyForm);
      setRevision((value) => value + 1);
      onChanged();
    } catch (failure) {
      setError(courtError(failure));
    } finally {
      busy.current = false;
      setSaving(false);
    }
  };

  const submit = (event) => {
    event.preventDefault();
    if (form.startTime >= form.endTime) {
      setError('Giờ bắt đầu phải trước giờ kết thúc.');
      return;
    }
    const payload = { ...form, startTime: `${form.startTime}:00`, endTime: `${form.endTime}:00` };
    act(
      () => (editing ? updateTimeSlot(editing.id, payload) : createTimeSlot(payload)),
      'Đã lưu khung giờ.',
    );
  };

  return (
    <Card>
      <CardContent className="space-y-4 p-5">
        <details open={expanded || undefined}>
          <summary className="cursor-pointer font-semibold">
            Quản lý danh mục khung giờ dùng chung
          </summary>
          <div className="space-y-4 pt-4">
            <p className="text-sm text-muted-foreground">
              Khung giờ dùng chung cho toàn hệ thống. Khung giờ đã có bảng giá không được đổi giờ
              hoặc trạng thái; hãy tạo khung giờ mới. Xóa là ngừng hoạt động, không xóa lịch sử.
            </p>
            {error && <SweetNotice>{error}</SweetNotice>}
            {notice && <SweetNotice icon="success">{notice}</SweetNotice>}
            <CrudFormDialog
              title="Quản lý khung giờ"
              busy={saving}
              error={error}
              openKey={editing?.id}
              onSubmit={submit}
            >
              <fieldset disabled={saving} className="flex flex-wrap items-end gap-3">
                <label className="text-sm">
                  Bắt đầu
                  <Input
                    aria-label="Khung giờ bắt đầu"
                    className="w-32"
                    type="time"
                    required
                    value={form.startTime}
                    onChange={(event) => setForm({ ...form, startTime: event.target.value })}
                  />
                </label>
                <label className="text-sm">
                  Kết thúc
                  <Input
                    aria-label="Khung giờ kết thúc"
                    className="w-32"
                    type="time"
                    required
                    value={form.endTime}
                    onChange={(event) => setForm({ ...form, endTime: event.target.value })}
                  />
                </label>
                <label className="text-sm">
                  Trạng thái
                  <NativeSearchableSelect
                    aria-label="Trạng thái khung giờ"
                    className="block h-9 rounded-md border bg-background px-2"
                    value={form.status}
                    onChange={(event) => setForm({ ...form, status: event.target.value })}
                  >
                    <option value="ACTIVE">Hoạt động</option>
                    <option value="INACTIVE">Ngừng hoạt động</option>
                  </NativeSearchableSelect>
                </label>
                <Button type="submit">
                  {saving ? 'Đang lưu...' : editing ? 'Lưu sửa khung giờ' : 'Thêm khung giờ'}
                </Button>
                {editing && (
                  <Button
                    type="button"
                    variant="outline"
                    onClick={() => {
                      setEditing(null);
                      setForm(emptyForm);
                    }}
                  >
                    Hủy sửa
                  </Button>
                )}
              </fieldset>
            </CrudFormDialog>
            <div className="flex flex-wrap items-center gap-3">
              <Button
                type="button"
                variant="outline"
                disabled={saving || loading}
                onClick={() =>
                  act(
                    generateStandardTimeSlots,
                    (data) => `Đã bổ sung ${data.added} khung giờ chuẩn.`,
                  )
                }
              >
                Sinh giờ chuẩn 30/60/90 phút
              </Button>
              <NativeSearchableSelect
                aria-label="Lọc khung giờ"
                className="h-9 rounded-md border bg-background px-2 text-sm"
                value={filter}
                onChange={(event) => setFilter(event.target.value)}
              >
                <option value="ACTIVE">Đang hoạt động</option>
                <option value="INACTIVE">Ngừng hoạt động</option>
                <option value="">Tất cả</option>
              </NativeSearchableSelect>
            </div>
            {loading ? (
              <p role="status">Đang tải khung giờ...</p>
            ) : (
              <div className="max-h-80 overflow-auto rounded-md border">
                <table className="w-full text-left text-sm">
                  <thead className="sticky top-0 bg-card">
                    <tr>
                      <th className="p-2">Giờ</th>
                      <th className="p-2">Trạng thái</th>
                      <th className="p-2">Thao tác</th>
                    </tr>
                  </thead>
                  <tbody>
                    {slots
                      .filter((slot) => !filter || slot.status === filter)
                      .map((slot) => (
                        <tr key={slot.id} className="border-t">
                          <td className="whitespace-nowrap p-2">
                            {slot.startTime.slice(0, 5)} – {slot.endTime.slice(0, 5)}
                          </td>
                          <td className="p-2">
                            {slot.status === 'ACTIVE' ? 'Hoạt động' : 'Ngừng hoạt động'}
                          </td>
                          <td className="p-2">
                            <div className="flex flex-wrap gap-2">
                              <Button
                                type="button"
                                size="sm"
                                variant="outline"
                                disabled={saving}
                                onClick={() => {
                                  setEditing(slot);
                                  setForm({
                                    startTime: slot.startTime.slice(0, 5),
                                    endTime: slot.endTime.slice(0, 5),
                                    status: slot.status,
                                  });
                                }}
                              >
                                Sửa
                              </Button>
                              {slot.status === 'ACTIVE' && (
                                <Button
                                  type="button"
                                  size="sm"
                                  variant="outline"
                                  disabled={saving}
                                  onClick={async (event) => {
                                    const target =
                                      event.currentTarget.closest('[data-slot="dialog-content"]') ||
                                      document.body;
                                    if (
                                      await showConfirmAlert(
                                        `Ngừng khung giờ ${slot.startTime.slice(0, 5)} – ${slot.endTime.slice(0, 5)}?`,
                                        target,
                                      )
                                    )
                                      act(() => deactivateTimeSlot(slot.id), 'Đã ngừng khung giờ.');
                                  }}
                                >
                                  Ngừng hoạt động
                                </Button>
                              )}
                            </div>
                          </td>
                        </tr>
                      ))}
                  </tbody>
                </table>
                {!slots.some((slot) => !filter || slot.status === filter) && (
                  <p className="p-4">Không có khung giờ phù hợp.</p>
                )}
              </div>
            )}
          </div>
        </details>
      </CardContent>
    </Card>
  );
}
