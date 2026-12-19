import { CircleHelp, X } from 'lucide-react';
import { useId, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';

export default function MatchResultHelp() {
  const id = useId();
  const trigger = useRef(null);
  const [open, setOpen] = useState(false);

  return (
    <div className="grid min-w-0 gap-3">
      <div className="flex items-center gap-2">
        <h3 className="font-semibold">Kết quả trận đấu</h3>
        <Button
          ref={trigger}
          type="button"
          variant="outline"
          size="icon-sm"
          aria-label="Giải thích Elo và Fair Play"
          aria-expanded={open}
          aria-controls={open ? id : undefined}
          onClick={() => setOpen(!open)}
        >
          <CircleHelp aria-hidden="true" />
        </Button>
      </div>
      {open && (
        <section
          id={id}
          aria-labelledby={id + '-title'}
          className="grid gap-4 rounded-xl border bg-muted/30 p-3 text-sm sm:p-4"
        >
          <header className="flex items-start justify-between gap-3">
            <div className="grid gap-1">
              <h4 id={id + '-title'} className="text-base font-semibold">Cách tính Elo và Fair Play</h4>
              <p className="text-muted-foreground">Các ví dụ dùng số liệu minh họa, độc lập với trận đang xem.</p>
            </div>
            <Button
              type="button"
              variant="ghost"
              size="icon-sm"
              aria-label="Đóng giải thích"
              onClick={() => {
                setOpen(false);
                trigger.current?.focus();
              }}
            >
              <X aria-hidden="true" />
            </Button>
          </header>

          <section className="grid gap-2 rounded-lg border bg-card p-3">
            <h5 className="font-semibold">Elo</h5>
            <p>R<sub>A</sub> và R<sub>B</sub> là Elo trung bình trước trận của các cầu thủ thực tế tham gia bên đội A và đội B.</p>
            <div className="flex flex-wrap items-center gap-x-5 gap-y-2 rounded-md bg-muted/60 px-3 py-2 font-medium tabular-nums">
              <span role="math" aria-label="E A bằng 1 chia cho 1 cộng 10 mũ (R B trừ R A) chia 400" className="inline-flex items-center gap-2">
                <span>E<sub>A</sub> =</span>
                <span className="inline-grid text-center">
                  <span className="border-b border-current">1</span>
                  <span className="pt-1">1 + 10<sup>(R<sub>B</sub> − R<sub>A</sub>)/400</sup></span>
                </span>
              </span>
              <span>E<sub>B</sub> = 1 − E<sub>A</sub></span>
              <span>Δ Elo = K × (S − E)</span>
            </div>
            <p><strong>K = 32.</strong> E là xác suất thắng kỳ vọng. S = 1 khi thắng, 0,5 khi hòa và 0 khi thua.</p>
            <p><strong>Elo mới = Elo cũ + Δ Elo đã làm tròn.</strong> Khi Δ Elo nằm đúng giữa hai số nguyên, trận thắng/thua làm tròn về số lớn hơn theo <code>Math.round</code>, còn trận hòa làm tròn ra xa 0.</p>
            <p>Trong trận đủ điều kiện tính Elo, mỗi cầu thủ thực tế tham gia nhận cùng mức biến động Elo của đội mình.</p>
          </section>

          <div className="grid gap-3 md:grid-cols-2">
            <section className="grid content-start gap-2 rounded-lg border bg-card p-3">
              <h5 className="font-semibold">Ví dụ 1 · Hai đội cùng Elo 200</h5>
              <p>E<sub>A</sub> = E<sub>B</sub> = 0,5. Khi đội A thắng:</p>
              <ul className="space-y-1 tabular-nums">
                <li>A thắng · 32 × (1 − 0,5) = <strong className="text-success-ink">+16 Elo</strong></li>
                <li>B thua · 32 × (0 − 0,5) = <strong className="text-destructive">−16 Elo</strong></li>
              </ul>
              <p>Cầu thủ có Elo 200 lên <strong className="text-success-ink">216</strong> ở đội A, hoặc xuống <strong className="text-destructive">184</strong> ở đội B.</p>
            </section>
            <section className="grid content-start gap-2 rounded-lg border bg-card p-3">
              <h5 className="font-semibold">Ví dụ 2 · Elo 200 gặp Elo 400</h5>
              <p>A có Elo 200, B có Elo 400. E<sub>A</sub> ≈ 0,2403 và E<sub>B</sub> ≈ 0,7597.</p>
              <ul className="space-y-1 tabular-nums">
                <li>A thắng · A <strong className="text-success-ink">+24</strong>, B <strong className="text-destructive">−24</strong></li>
                <li>B thắng · B <strong className="text-success-ink">+8</strong>, A <strong className="text-destructive">−8</strong></li>
              </ul>
              <p>Khi thắng, đội có kỳ vọng E thấp hơn sẽ có chênh lệch 1 − E lớn hơn, nên được cộng nhiều Elo hơn.</p>
            </section>
          </div>

          <section className="grid gap-2 rounded-lg border bg-card p-3">
            <h5 className="font-semibold">Điểm tinh thần Fair Play</h5>
            <p>Chỉ nhận số nguyên ≤ 0. Điểm 0 nghĩa là không bị trừ điểm tinh thần. Điểm càng âm thì mức phạt càng lớn.</p>
            <p>Điểm được cộng dồn qua các trận vòng bảng. Khi các tiêu chí trước đó bằng nhau, đội có tổng Fair Play cao hơn được xếp trên. Điều này có thể ảnh hưởng suất đi tiếp. Tỷ số, điểm vòng bảng và Elo được tính riêng.</p>
            <p className="rounded-md bg-muted/60 px-3 py-2"><strong>Ví dụ:</strong> Hai đội cùng 7 điểm và bằng nhau ở các tiêu chí trước Fair Play. Đội A có −1 được xếp trên đội B có −4. Cả hai vẫn giữ 7 điểm.</p>
          </section>
        </section>
      )}
    </div>
  );
}
