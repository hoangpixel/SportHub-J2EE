import { it, expect, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { ModernAuthSlider } from './ModernAuthSlider';
import { finishLogin } from '@/services/loginSession';
vi.mock('@/components/auth/GoogleSignIn', () => ({ default: ({ onSuccess }) => <button type="button" onClick={() => onSuccess({ accessToken: 'provider-session' })}>Google API sign in</button> }));
vi.mock('@/services/loginSession', () => ({ finishLogin: vi.fn() }));
it('routes the existing Google authentication component into the login session', async () => {
  render(<MemoryRouter><ModernAuthSlider /></MemoryRouter>);
  expect(screen.getAllByRole('button', { name: 'Google API sign in' })).toHaveLength(1);
  await userEvent.click(screen.getByRole('button', { name: 'Google API sign in' }));
  await waitFor(() => expect(finishLogin).toHaveBeenCalledWith({ accessToken: 'provider-session' }, expect.any(Function), undefined));
});
