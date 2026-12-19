import { chooseDropdownOption } from '@/test/choose-dropdown-option';
import { act, cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import CourtReviews from './court-reviews';
import VenueRating from './venue-rating';
import { reviewApi } from '@/services/reviewService';

vi.mock('@/services/reviewService', () => ({
  reviewApi: { publicReviews: vi.fn(), rating: vi.fn() },
  reviewError: (error) => error.message,
}));

const courts = [
  { id: 1, name: 'Sân Một' },
  { id: 2, name: 'Sân Hai' },
];
const result = (content, totalElements = content.length, totalPages = 1) => ({
  content,
  totalElements,
  totalPages,
});

beforeEach(() => {
  vi.resetAllMocks();
  reviewApi.rating.mockResolvedValue(null);
});

afterEach(cleanup);

describe('public court reviews', () => {
  it('shows empty states and uses Vietnamese rating formatting', async () => {
    const { rerender } = render(<CourtReviews courts={[]} />);
    expect(screen.getByText('Chưa có sân để hiển thị đánh giá.')).toBeTruthy();
    reviewApi.publicReviews.mockResolvedValue(result([], 0, 0));
    rerender(<CourtReviews courts={courts.slice(0, 1)} />);
    expect(screen.getByText('Sân Một')).toBeTruthy();
    expect(screen.queryByRole('combobox')).toBeNull();
    expect(await screen.findByText('Chưa có điểm · 0 đánh giá công khai')).toBeTruthy();
    rerender(<VenueRating averageRating={4.6667} reviewCount={12} />);
    expect(screen.getByText('4,67 · 12 đánh giá')).toBeTruthy();
  });

  it('loads five at a time and ignores a late result after switching courts from page two', async () => {
    let resolvePrevious;
    const firstPage = Array.from({ length: 5 }, (_, index) => ({
      id: index,
      author: 'Người chơi ' + index,
      rating: 4,
      comment: index === 0 ? '<b>Văn bản</b>' : '',
      createdAt: '2026-10-01T12:00:00',
      updatedAt: index === 0 ? '2026-10-02T12:00:00' : null,
    }));
    reviewApi.rating.mockResolvedValue(4.6667);
    reviewApi.publicReviews
      .mockResolvedValueOnce(result(firstPage, 6, 2))
      .mockImplementationOnce(
        () =>
          new Promise((resolve) => {
            resolvePrevious = resolve;
          }),
      )
      .mockResolvedValueOnce(result([{ id: 7, author: 'Đánh giá sân Hai', rating: 5 }]));
    render(<CourtReviews courts={courts} />);
    const first = await screen.findByText('Người chơi 0');
    expect(screen.getAllByRole('article')).toHaveLength(5);
    expect(within(first.closest('article')).getByText('<b>Văn bản</b>').children).toHaveLength(0);
    expect(screen.getByText('Đã chỉnh sửa')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Sau' }));
    await chooseDropdownOption(screen.getByRole('combobox', { name: 'Chọn sân để xem đánh giá' }), '2');
    expect(await screen.findByText('Đánh giá sân Hai')).toBeTruthy();
    const requests = reviewApi.publicReviews.mock.calls;
    expect(requests.map((call) => call.slice(0, 3))).toEqual([
      [1, 0, 5],
      [1, 1, 5],
      [2, 0, 5],
    ]);
    expect(requests[1][3].aborted).toBe(true);
    await act(async () =>
      resolvePrevious(result([{ id: 8, author: 'Kết quả cũ', rating: 4 }], 6, 2)),
    );
    expect(screen.queryByText('Kết quả cũ')).toBeNull();
    expect(screen.getByText('Đánh giá sân Hai')).toBeTruthy();
  });

  it('offers retry after a public request fails', async () => {
    reviewApi.publicReviews
      .mockRejectedValueOnce(new Error('Mất kết nối'))
      .mockResolvedValueOnce(result([], 0, 0));
    render(<CourtReviews courts={courts} />);
    expect((await screen.findByRole('alert')).textContent).toBe('Mất kết nối');
    fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }));
    expect(await screen.findByText('Sân này chưa có đánh giá công khai.')).toBeTruthy();
  });
});
