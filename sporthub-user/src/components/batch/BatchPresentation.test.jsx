import { it, expect } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import { BatchRowReport } from './BatchPresentation';
import { errorLabel } from './batchLabels';

it('shows persisted row outcomes with distinct accessible text, icons and light/dark colors', () => {
  const outcomes = [
    ['SUCCESS', 'Thành công', 'emerald', 'lucide-circle-check'],
    ['REJECTED', 'Bị từ chối', 'amber', 'lucide-circle-alert'],
    ['FAILED', 'Thất bại', 'red', 'lucide-circle-x'],
    ['UNRESOLVED', 'Cần đối chiếu', 'sky', 'lucide-clock'],
  ];
  render(
    <ul>
      {outcomes.map(([outcome], index) => (
        <BatchRowReport
          key={outcome}
          row={{ rowNumber: index + 2, outcome, code: 'INVALID_DEFAULTMATCHDURATIONMINUTES' }}
        />
      ))}
    </ul>,
  );
  screen.getAllByRole('listitem').forEach((row, index) => {
    const [status, label, color, icon] = outcomes[index];
    expect(row.dataset.outcome).toBe(status);
    const text = within(row).getByText(label);
    expect(text.className).toContain(`text-${color}-700`);
    expect(text.className).toContain(`dark:text-${color}-400`);
    expect(row.querySelector(`svg[class*="${icon}"]`)).toBeTruthy();
    expect(within(row).getByText('Thời lượng phải là số nguyên dương hợp lệ').className).toContain(
      'break-words',
    );
  });
  expect(errorLabel('SPORT_NAME_EXISTS')).toBe('Tên môn thể thao đã tồn tại');
  expect(errorLabel('INVALID_DEFAULTMATCHDURATIONMINUTES')).not.toContain('2147483647');
});
