import { useEffect, useRef, useState } from 'react';
import { Clock, MapPin, Shield, Trophy } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { StatusBadge } from '@/components/shared';
import { cn } from '@/services/utils';
import { confirmedGroupPlaces, groupMatches, groupTitle, knockoutDisplay, matchStatus, orderedMatches, scheduledMatch } from './competition-display';
import { bracketPaths, qualificationRoutes } from './bracket-connectors';

function BracketConnectors({ bracketRef, matches, groups, routes }) {
  const [paths, setPaths] = useState([]);
  useEffect(() => {
    const bracket = bracketRef.current;
    if (!bracket) return;
    const items = [...bracket.querySelectorAll('[data-bracket-anchor]')];
    function measure() {
      const origin = bracket.getBoundingClientRect();
      const anchors = new Map(items.map((item) => {
        const box = item.getBoundingClientRect();
        return [item.dataset.bracketAnchor, {
          left: box.left - origin.left, right: box.right - origin.left,
          top: box.top - origin.top,
          bottom: box.bottom - origin.top,
          y: box.top + box.height / 2 - origin.top,
        }];
      }));
      setPaths(bracketPaths({ anchors, matches, groups, routes }));
    }
    measure();
    if (typeof ResizeObserver === 'undefined') return;
    const observer = new ResizeObserver(measure);
    observer.observe(bracket);
    items.forEach((item) => observer.observe(item));
    return () => observer.disconnect();
  }, [bracketRef, matches, groups, routes]);
  return (
    <svg
      aria-hidden="true"
      className="pointer-events-none absolute inset-0 size-full text-muted-foreground"
    >
      {paths.map((path) => (
        <path
          key={path.key}
          data-bracket-connector={path.kind}
          d={path.d}
          fill="none"
          stroke="currentColor"
          strokeWidth="1.5"
          strokeLinejoin="round"
        />
      ))}
    </svg>
  );
}

export function CompetitionBracket({ bracketRounds = [], groupRounds = [], standings = {}, entries, onSelectMatch }) {
  const bracketRef = useRef(null);
  const viewportRef = useRef(null);
  const [overflowing, setOverflowing] = useState(false);
  const matches = knockoutDisplay(bracketRounds);
  const final = matches.find((m) => m.isFinal && !m.isThirdPlace);
  const bronze = matches.filter((m) => m.isThirdPlace);
  const unlinked = matches.filter((m) => !m.isThirdPlace && m.depth == null);
  const depths = [...new Set(matches.filter((m) => m.depth > 0).map((m) => m.depth))].sort((a, b) => b - a);
  const hasGroups = groupRounds.length > 0;
  const hasDiagram = !!final || hasGroups;
  const split = Math.ceil(groupRounds.length / 2);
  const routes = qualificationRoutes(matches.filter((match) => !match.isThirdPlace), groupRounds);

  useEffect(() => {
    const viewport = viewportRef.current;
    if (!viewport) return;
    const measure = () => setOverflowing(viewport.scrollWidth > viewport.clientWidth + 1);
    measure();
    if (typeof ResizeObserver === 'undefined') return;
    const observer = new ResizeObserver(measure);
    observer.observe(viewport);
    observer.observe(bracketRef.current);
    return () => observer.disconnect();
  }, [hasDiagram]);
  const groupColumn = (groups, reverse = false) => groups.length ? (
    <div className="flex shrink-0 flex-col justify-center gap-6">
      {groups.map((group) => <GroupBracket key={group.id} group={group} reverse={reverse}
        qualifiers={[
          ...routes.filter((route) => route.groupId === group.id && route.matchId),
          ...(entries ? confirmedGroupPlaces(group, standings[group.id], matches, entries) : []),
        ]} />)}
    </div>
  ) : null;
  const card = (match) => (
    <div key={match.id} data-bracket-match={match.id} data-bracket-anchor={'match:' + match.id} className="relative">
      <MatchCard match={match} anchorSlots onSelect={onSelectMatch && (() => onSelectMatch(match))} />
    </div>
  );
  const bronzeCards = bronze.length > 0 && (
    <section aria-label="Tranh hạng ba" data-bracket-anchor="bronze" className="space-y-2">
      {bronze.map((match) => (
        <MatchCard key={match.id} match={match} onSelect={onSelectMatch && (() => onSelectMatch(match))} />
      ))}
    </section>
  );
  const columns = (side, order) => order.map((depth) => {
    const rows = matches.filter((m) => m.depth === depth && m.side === side);
    return rows.length ? (
      <div key={depth + side} className="flex w-(--bracket-card-width) shrink-0 flex-col justify-around gap-4">
        {rows.map(card)}
      </div>
    ) : null;
  });

  if (!matches.length) return <p className="text-sm text-muted-foreground">Chưa có trận đấu.</p>;

  return (
    <div className="min-w-0 space-y-4">
      {hasDiagram && overflowing && <p className="px-3 pt-3 text-xs text-muted-foreground">Cuộn ngang để xem toàn bộ sơ đồ.</p>}
      {hasDiagram && (
        <div ref={viewportRef} role="region" aria-label="Sơ đồ nhánh đấu" tabIndex={0} className="@container overflow-x-auto px-3 py-4 sm:px-5">
          <div ref={bracketRef} style={routes.length ? { paddingBottom: routes.length * 8 } : undefined} className={cn(
            'relative isolate mx-auto flex w-max min-w-full items-stretch justify-center gap-8 [--bracket-card-width:13rem] [--bracket-final-width:14rem]',
            hasGroups && 'gap-5 [--bracket-card-width:12rem] [--bracket-final-width:13rem] @max-[80rem]:[--bracket-card-width:11rem] @max-[80rem]:[--bracket-final-width:12rem]',
          )}>
            <BracketConnectors bracketRef={bracketRef} matches={matches} groups={groupRounds} routes={routes} />
            {groupColumn(groupRounds.slice(0, split))}
            {final ? (
              <>
                {columns('TEAM1', depths)}
                <div className="relative grid w-(--bracket-final-width) shrink-0 grid-rows-[1fr_auto_1fr]">
                  <div className="row-start-2 grid gap-2">
                    <Trophy className="mx-auto size-8 text-warning-text" aria-hidden="true" />
                    {card(final)}
                  </div>
                  {bronzeCards && (
                    <div className="row-start-3 self-start" style={{ marginTop: Math.max(32, routes.length * 8 + 8) }}>
                      {bronzeCards}
                    </div>
                  )}
                </div>
                {columns('TEAM2', [...depths].reverse())}
              </>
            ) : (
              <div className="grid w-(--bracket-final-width) shrink-0 content-center gap-3">
                {unlinked.map(card)}
              </div>
            )}
            {groupColumn(groupRounds.slice(split), true)}
          </div>
        </div>
      )}
      {!!unlinked.length && (final || !hasGroups) && (
        <div className="grid gap-3 px-3 sm:grid-cols-2 xl:grid-cols-3">
          {unlinked.map(card)}
        </div>
      )}
      {!final && bronzeCards && (
        <div className="mx-auto w-full max-w-xs px-3 pb-4">{bronzeCards}</div>
      )}
    </div>
  );
}

function GroupBracket({ group, reverse, qualifiers }) {
  const name = groupTitle(group.name);
  const completed = group.matches.filter(({ status }) => status === 'COMPLETED').length;
  const places = [...new Map(qualifiers.map((q) => [q.placement, q])).values()]
    .sort((a, b) => a.placement - b.placement);
  return (
    <section aria-label={'Vòng bảng · ' + name} className="flex items-center gap-4 @max-[80rem]:gap-3">
      <div className={cn('flex w-52 shrink-0 flex-col gap-2.5 @max-[80rem]:w-48', reverse && 'order-last')}>
        <header className="relative z-[1] rounded-lg border bg-muted px-3 py-2">
          <h4 className="text-sm font-semibold">{name}</h4>
          <p className="text-xs text-muted-foreground">{group.entryIds?.length ?? 0} đội · {completed}/{group.matches.length} trận đã kết thúc</p>
        </header>
        {groupMatches([group]).map(([number, matches]) => (
          <section key={number} className="space-y-1.5">
            <h5 className="text-xs font-medium text-muted-foreground">Lượt trận {number}</h5>
            {orderedMatches(matches).map((match) => (
              <div key={match.id} data-bracket-anchor={'group-match:' + match.id}>
                <MatchCard match={match} compact />
              </div>
            ))}
          </section>
        ))}
      </div>
      <div data-bracket-anchor={'rank:' + group.id} className="relative z-[1] w-26 shrink-0 rounded-lg border bg-card text-center text-xs shadow-sm @max-[80rem]:w-24">
        <h5 className="rounded-t-lg bg-muted px-2 py-2 font-semibold">Xếp hạng {name.replace(/^Bảng\b/, 'bảng')}</h5>
        {places.length ? places.map((place) => (
          <p key={place.placement} data-bracket-anchor={`rank:${group.id}:${place.placement}`}
            className="border-t px-2 py-2 text-muted-foreground">
            {place.label}
            {place.teamName && <strong className="block break-words text-foreground">{place.teamName}</strong>}
          </p>
        )) : <p className="border-t px-2 py-2 text-muted-foreground">Chờ xác định suất đi tiếp</p>}
      </div>
    </section>
  );
}

export function MatchCard({ match, onSelect, compact, anchorSlots }) {
  const home = match.team1Name || match.team1Source || 'Chờ xác định';
  const away = match.team2Name || match.team2Source || 'Chờ xác định';
  const [state, tone] = matchStatus[match.status] ?? ['Chưa xác định', 'neutral'];
  const hasScores = ['COMPLETED', 'IN_PROGRESS'].includes(match.status);
  const showTime = match.scheduledStartAt || match.status === 'SCHEDULED';
  const wins = (side) => match.status === 'COMPLETED' && match.winnerEntryId != null
    ? match.winnerEntryId === match[side === 1 ? 'homeEntryId' : 'awayEntryId']
    : match.status === 'COMPLETED' && match.winnerTeamId != null && match.winnerTeamId === match[`team${side}Id`];
  return (
    <article
      aria-label={home + ' – ' + away}
      className={cn(
        'relative z-[1] min-w-0 overflow-hidden rounded-xl border bg-card text-sm shadow-sm',
        match.isFinal && 'border-warning/60 ring-1 ring-warning/25',
      )}
    >
      <div className={cn('flex flex-wrap items-center justify-between gap-1.5 border-b bg-muted/60 px-3', compact ? 'py-1' : 'py-2')}>
        <span className="text-xs font-semibold">{match.label || 'Trận ' + match.matchNumber}</span>
        <StatusBadge tone={tone} dot={false} className="text-[10px]">{state}</StatusBadge>
      </div>
      <TeamRow name={home} known={!!match.team1Name} logoUrl={match.team1LogoUrl} score={hasScores ? match.team1Score : null} winner={wins(1)} compact={compact} anchor={anchorSlots ? `slot:${match.id}:team1` : undefined} />
      <TeamRow name={away} known={!!match.team2Name} logoUrl={match.team2LogoUrl} score={hasScores ? match.team2Score : null} winner={wins(2)} compact={compact} anchor={anchorSlots ? `slot:${match.id}:team2` : undefined} />
      {(showTime || match.courtName || onSelect) && (
        <div className="flex flex-wrap gap-x-3 gap-y-1 border-t px-3 py-2 text-xs text-muted-foreground">
          {showTime && <span className="flex items-center gap-1"><Clock className="size-3 shrink-0" aria-hidden="true" />{scheduledMatch(match.scheduledStartAt)}</span>}
          {match.courtName && <span className="flex min-w-0 items-center gap-1"><MapPin className="size-3 shrink-0" aria-hidden="true" />{match.courtName}</span>}
          {onSelect && <Button size="xs" variant="outline" onClick={onSelect}>Chi tiết trận</Button>}
        </div>
      )}
    </article>
  );
}

function TeamRow({ name, known, logoUrl, score, winner, compact, anchor }) {
  const [failed, setFailed] = useState(null);
  return (
    <div data-bracket-anchor={anchor} className={cn('flex min-w-0 items-center gap-2 px-3 [&+&]:border-t', compact ? 'py-1' : 'py-2', winner && 'bg-success/10')}>
      {logoUrl && failed !== logoUrl ? (
        <img className="size-5 shrink-0 rounded object-contain" src={logoUrl} alt="" onError={() => setFailed(logoUrl)} />
      ) : known ? (
        <span aria-hidden="true" className="grid size-5 shrink-0 place-items-center rounded bg-muted text-[9px] font-semibold text-muted-foreground">{name.slice(0, 2).toLocaleUpperCase('vi')}</span>
      ) : <Shield className="size-5 shrink-0 rounded bg-muted p-0.5 text-muted-foreground" aria-hidden="true" />}
      <span className={cn('min-w-0 flex-1 break-words text-xs font-medium',
        winner && 'font-bold text-success-ink', !known && 'text-muted-foreground')}>
        {name}
        {winner && <span className="sr-only"> (thắng)</span>}
      </span>
      <span className="ml-auto shrink-0 text-right font-mono text-xs font-bold tabular-nums">{score ?? '—'}</span>
    </div>
  );
}
