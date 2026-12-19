import { useState } from 'react';
import { Users, Shield, Edit, UserPlus, LogOut, UserRoundMinus } from 'lucide-react';
import { Card, CardContent } from '@/components/ui/card';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import TeamMembershipConfirm from './TeamMembershipConfirm';
export default function TeamUnavailableDetail() {
  const [preview, setPreview] = useState(false);
  return (
    <section className="space-y-4" aria-label="Chi tiết đội chưa khả dụng">
      <p role="status" className="text-sm text-muted-foreground">
        Bố cục chi tiết được giữ theo bản .NET. Java chưa có admin-global inventory hoặc membership;
        các trường dưới đây chưa được máy chủ xác nhận.
      </p>
      <div className="grid gap-6 lg:grid-cols-3">
        <Card className="rounded-2xl">
          <CardContent className="space-y-4 p-6">
            <div className="flex size-16 items-center justify-center rounded-2xl bg-primary/10 text-primary">
              <Users className="size-8" />
            </div>
            <h2 className="text-xl font-bold">Chi tiết đội</h2>
            <p className="text-sm text-muted-foreground">Môn / trạng thái: Chưa xác định</p>
            <p className="text-sm">Chủ đội: Chưa xác định</p>
            <p className="text-sm">Mô tả: Chưa có dữ liệu máy chủ</p>
            <p className="flex items-center gap-2 text-sm">
              <Users className="size-4" />
              Số thành viên: Chưa xác định
            </p>
            <div className="flex flex-wrap gap-2">
              <Button disabled variant="outline">
                <Edit className="size-4" />
                Chỉnh sửa / Thay logo
              </Button>
              <Button disabled variant="outline">
                <LogOut className="size-4" />
                Rời đội
              </Button>
            </div>
          </CardContent>
        </Card>
        <Card className="rounded-2xl lg:col-span-2">
          <CardContent className="space-y-4 p-6">
            <h2 className="flex items-center gap-2 font-bold">
              <Shield className="size-4" />
              Thành viên của đội
            </h2>
            <div className="flex gap-2">
              <Input
                disabled
                type="email"
                aria-label="Email người được mời (chưa khả dụng)"
                placeholder="Email tài khoản SportHub đã đăng ký"
              />
              <Button disabled>
                <UserPlus className="size-4" />
                Gửi lời mời
              </Button>
            </div>
            <p className="text-sm text-muted-foreground">
              Chưa có API member inventory; không suy luận owner là thành viên hoặc hiển thị người
              dùng mẫu.
            </p>
            <div className="rounded-xl border p-4">
              <h3 className="font-bold">
                {"Lời mời đang chờ "}
                <span className="rounded-full bg-primary/10 px-2 text-xs text-primary">
                  Chưa xác định
                </span>
              </h3>
              <p className="mt-2 text-sm text-muted-foreground">
                Invitation runtime chưa được duyệt.
              </p>
            </div>
            <Button variant="outline" onClick={() => setPreview(true)}>
              <UserRoundMinus className="size-4" />
              Xem hộp thoại thành viên (không gửi)
            </Button>
          </CardContent>
        </Card>
      </div>
      <TeamMembershipConfirm
        action={preview ? { kind: 'remove' } : null}
        preview
        busy={false}
        onCancel={() => setPreview(false)}
        onConfirm={() => {}}
      />
    </section>
  );
}
