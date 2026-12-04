export const TEAM_TOURNAMENT_UNAVAILABLE =
  'Chưa thể lưu thay đổi: chưa có dữ liệu đội/giải thật và runtime chưa được phê duyệt. Không có yêu cầu thay đổi nào được gửi.';

export default function DemoDataNotice({ detail = false }) {
  return (
    <aside
      role="note"
      className="mb-6 rounded-xl border border-amber-500/40 bg-amber-500/10 p-4 text-sm leading-relaxed"
    >
      <p className="font-semibold">
        Dữ liệu minh họa — không phải dữ liệu tài khoản hoặc giải đấu trên máy chủ
      </p>
      <p className="mt-1">
        Danh sách đội, thành viên, giải, trạng thái và sơ đồ bên dưới chỉ để xem giao diện. Tạo/sửa
        đội, mời thành viên, đăng ký và duyệt giải hiện chưa khả dụng. Không có thay đổi nào được
        lưu.
      </p>
      {detail && (
        <p className="mt-1">
          Các nhãn đã duyệt/đang mở trong bản minh họa không chứng minh quyền hay điều kiện tham gia
          thực tế.
        </p>
      )}
    </aside>
  );
}
