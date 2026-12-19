import { chooseDropdownOption } from '@/test/choose-dropdown-option';
import { useState } from 'react';
import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, render, screen, fireEvent, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import TournamentFormatOptions from './TournamentFormatOptions';
import { supportedCounts, defaultOptions, formatOptions } from '@/services/tournamentFormats';
afterEach(cleanup);
const button = (n) => screen.getByRole('button', { name: 'Thể thức ' + n + ' đội' });
const expand = (n) => fireEvent.click(button(n));
it.each(supportedCounts)(
  'capacity %i has exactly the supported cards, all collapsed by default',
  (maxTeams) => {
    const { container } = render(
      <TournamentFormatOptions options={defaultOptions} option={vi.fn()} maxTeams={maxTeams} />,
    );
    const triggers = screen.getAllByRole('button', { name: /^Thể thức [0-9]+ đội$/ });
    expect(triggers.map((b) => b.getAttribute('aria-label'))).toEqual(
      supportedCounts.filter((n) => n <= maxTeams).map((n) => 'Thể thức ' + n + ' đội'),
    );
    expect(triggers.every((b) => b.getAttribute('aria-expanded') === 'false')).toBe(true);
    expect(screen.queryByRole('region', { name: /^Thể thức/ })).toBeNull();
    expect(container.querySelector('fieldset > div').className).toContain('sm:grid-cols-2');
    expect(container.querySelector('fieldset > div').className).toContain('items-start');
    if (maxTeams < 12) expect(screen.queryByRole('button', { name: 'Thể thức 12 đội' })).toBeNull();
  },
);
it('opening another card collapses the previous one, and opening a card twice collapses it', () => {
  const option = vi.fn();
  render(<TournamentFormatOptions options={defaultOptions} option={option} maxTeams={32} />);
  expand(4);
  expect(button(4).getAttribute('aria-expanded')).toBe('true');
  expand(12);
  expect(button(4).getAttribute('aria-expanded')).toBe('false');
  expect(button(12).getAttribute('aria-expanded')).toBe('true');
  expect(screen.getAllByRole('region', { name: /^Thể thức/ })).toHaveLength(1);
  expand(12);
  expect(screen.queryByRole('region', { name: /^Thể thức/ })).toBeNull();
  expect(option).not.toHaveBeenCalled();
});
function Harness() {
  const [options, setOptions] = useState(defaultOptions);
  return (
    <TournamentFormatOptions
      options={options}
      option={(key, value) => setOptions((o) => ({ ...o, [key]: value }))}
      maxTeams={16}
    />
  );
}
it('switching and collapsing cards preserves valid mode, final, third and shared criterion values', async () => {
  render(<Harness />);
  expand(4);
  await chooseDropdownOption(screen.getByLabelText('Chế độ 4 đội'), 'RoundRobin');
  expand(5);
  fireEvent.click(screen.getByLabelText('Chung kết sau vòng tròn 5 đội'));
  fireEvent.click(screen.getByLabelText('Tranh hạng ba cho 5 đội'));
  expand(12);
  await chooseDropdownOption(screen.getByLabelText('Số bảng 12 đội'), 'FourGroups');
  await chooseDropdownOption(screen.getByLabelText('Tiêu chí bằng điểm vòng bảng'), 'GdFirst');
  expand(4);
  expect(screen.getByLabelText('Chế độ 4 đội').dataset.value).toBe('RoundRobin');
  expect(screen.queryByLabelText('Tranh hạng ba cho 4 đội')).toBeNull();
  expand(5);
  expect(screen.getByLabelText('Chung kết sau vòng tròn 5 đội').checked).toBe(true);
  expect(screen.getByLabelText('Tranh hạng ba cho 5 đội').checked).toBe(true);
  expand(5);
  expand(12);
  expect(screen.getByLabelText('Số bảng 12 đội').dataset.value).toBe('FourGroups');
  expect(screen.getByLabelText('Tiêu chí bằng điểm vòng bảng').dataset.value).toBe('GdFirst');
});
it('capacity changes collapse cards and remove unreachable panels without writing any option', () => {
  const option = vi.fn();
  const { rerender } = render(
    <TournamentFormatOptions options={defaultOptions} option={option} maxTeams={16} />,
  );
  expand(12);
  rerender(<TournamentFormatOptions options={defaultOptions} option={option} maxTeams={4} />);
  expect(screen.queryByRole('button', { name: 'Thể thức 12 đội' })).toBeNull();
  expect(button(4).getAttribute('aria-expanded')).toBe('false');
  expect(option).not.toHaveBeenCalled();
});
it('preview starts collapsed and exposes only relevant group/final/third settings', () => {
  const option = vi.fn();
  const { rerender } = render(
    <TournamentFormatOptions
      options={defaultOptions}
      option={option}
      maxTeams={16}
      actualCount={4}
    />,
  );
  expect(button(4).getAttribute('aria-expanded')).toBe('false');
  expand(4);
  expect(screen.queryByLabelText('Tiêu chí bằng điểm vòng bảng')).toBeNull();
  expect(screen.queryByRole('button', { name: 'Thể thức 12 đội' })).toBeNull();
  expect(screen.getByLabelText('Tranh hạng ba cho 4 đội')).toBeTruthy();
  rerender(
    <TournamentFormatOptions
      options={{ ...defaultOptions, fourTeams: 'RoundRobin' }}
      option={option}
      maxTeams={16}
      actualCount={4}
    />,
  );
  expect(screen.getByRole('region', { name: 'Thiết lập chung cho vòng bảng' })).toBeTruthy();
  expect(screen.getByLabelText('Tiêu chí bằng điểm vòng bảng')).toBeTruthy();
  expect(screen.queryByLabelText('Tranh hạng ba cho 4 đội')).toBeNull();
  rerender(
    <TournamentFormatOptions
      options={defaultOptions}
      option={option}
      maxTeams={16}
      actualCount={5}
    />,
  );
  expect(button(5).getAttribute('aria-expanded')).toBe('false');
  expand(5);
  expect(screen.getByLabelText('Chung kết sau vòng tròn 5 đội')).toBeTruthy();
  expect(screen.getByLabelText('Tranh hạng ba cho 5 đội')).toBeTruthy();
  rerender(
    <TournamentFormatOptions
      options={defaultOptions}
      option={option}
      maxTeams={16}
      actualCount={8}
    />,
  );
  expand(8);
  expect(screen.queryByLabelText(/Tranh hạng ba/)).toBeNull();
  expect(screen.queryByLabelText(/Chung kết sau/)).toBeNull();
  expect(screen.getByLabelText('Tiêu chí bằng điểm vòng bảng')).toBeTruthy();
});
it('cards use compact theme-aware natural sizing and keyboard-operable controls', async () => {
  const user = userEvent.setup();
  render(<TournamentFormatOptions options={defaultOptions} option={vi.fn()} maxTeams={4} />);
  const trigger = button(4),
    card = trigger.parentElement;
  expect(card.className).toContain('self-start');
  expect(card.className).toContain('bg-card');
  expect(card.className).toContain('dark:border-white/10');
  expect(card.className).not.toMatch(/min-h-|h-[0-9]/);
  expect(trigger.querySelector('span[aria-hidden="true"]').className).toContain(
    'dark:bg-primary/15',
  );
  trigger.focus();
  await user.keyboard('{Enter}');
  expect(trigger.getAttribute('aria-expanded')).toBe('true');
  await user.keyboard(' ');
  expect(trigger.getAttribute('aria-expanded')).toBe('false');
});
it('read-only cards keep selection summary and shared rules without editable controls', () => {
  render(
    <TournamentFormatOptions
      options={{ ...defaultOptions, hasThirdPlace: true }}
      maxTeams={5}
      readOnly
    />,
  );
  expand(5);
  expect(
    within(screen.getByRole('region', { name: 'Thể thức 5 đội' })).getByText('Hạng ba: Có'),
  ).toBeTruthy();
  expect(screen.queryByRole('checkbox')).toBeNull();
  expect(screen.queryByRole('combobox')).toBeNull();
});
it('transport retains required legacy enum defaults but never stale inactive settings', () => {
  const source = {
    fourTeams: 'RoundRobin',
    twelveTeams: 'FourGroups',
    hasFinal: true,
    hasThirdPlace: true,
    tieBreaker: 'GdFirst',
  };
  expect(formatOptions(source, 4)).toEqual({
    fourTeams: 'RoundRobin',
    twelveTeams: 'ThreeGroups',
    hasFinal: false,
    hasThirdPlace: false,
    tieBreaker: 'GdFirst',
  });
  expect(formatOptions(source, 8)).toEqual({
    ...source,
    twelveTeams: 'ThreeGroups',
  });
  expect(formatOptions(source, 16)).toEqual(source);
  expect(formatOptions(source, 16, 3)).toEqual({
    fourTeams: 'Knockout',
    twelveTeams: 'ThreeGroups',
    hasFinal: false,
    hasThirdPlace: false,
    tieBreaker: 'GdFirst',
  });
  for (const count of [2, 13, 14, 15, 17, 31, 33])
    expect(() => formatOptions(source, count)).toThrow('UNSUPPORTED_TEAM_COUNT');
  expect(() => formatOptions(source, 8, 12)).toThrow('UNSUPPORTED_TEAM_COUNT');
});
