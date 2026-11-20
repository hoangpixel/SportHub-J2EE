import RankPanel from '../components/rank-panel';
import { Trophy } from 'lucide-react';
export default function RanksPage() {
  return <div className="mx-auto w-full min-w-0 max-w-6xl space-y-7 px-4 py-8 sm:px-6 sm:py-10 lg:px-8">
    <header className="space-y-3">
      <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-widest text-muted-foreground"><Trophy aria-hidden="true" className="size-4" />SportHub Rankings</div>
      <h1 className="text-2xl font-bold tracking-tight sm:text-3xl">Bảng xếp hạng thể thao</h1>
      <p className="max-w-2xl text-sm leading-relaxed text-muted-foreground">Theo dõi thành tích cá nhân và khám phá những người chơi dẫn đầu ở từng môn thể thao.</p>
    </header>
    <RankPanel variant="full" />
  </div>;
}
