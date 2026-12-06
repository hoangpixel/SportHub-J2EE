import { readFileSync } from 'node:fs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import Swal from 'sweetalert2';
import { confirmDeleteAlert, showConfirmAlert, showErrorAlert, showSuccessAlert } from './toast';

const theme = readFileSync('src/index.css', 'utf8');
const themeRules = theme.slice(theme.indexOf('html .swal2-popup'), theme.indexOf('.dark .mapboxgl'));
const palette = (element, name) => getComputedStyle(element).getPropertyValue(name).trim();

function installTheme() {
  const style = document.createElement('style');
  style.dataset.sweetalertTestTheme = '';
  style.textContent = themeRules;
  document.head.append(style);
}

beforeEach(() => {
  vi.spyOn(window, 'scrollTo').mockImplementation(() => {});
});

afterEach(() => {
  Swal.close();
  document.querySelector('[data-sweetalert-test-theme]')?.remove();
  vi.restoreAllMocks();
});

describe('SportHub SweetAlert2 buttons', () => {
  it.each([
    ['success', () => showSuccessAlert('Success')],
    ['error', () => showErrorAlert('Error')],
    ['warning', () => Swal.fire({ title: 'Warning', icon: 'warning' })],
  ])('%s acknowledgements use the shared confirm palette', async (icon, open) => {
    const alert = open();
    installTheme();
    const confirm = Swal.getConfirmButton();
    expect(Swal.getIcon().classList.contains('swal2-' + icon)).toBe(true);
    expect(confirm.classList.contains('swal2-styled')).toBe(true);
    expect(confirm.classList.contains('swal2-danger-confirm')).toBe(false);
    expect(confirm.style.getPropertyValue('--swal2-confirm-button-background-color')).toBe('');
    expect(palette(Swal.getPopup(), '--swal2-confirm-button-background-color')).toBe('var(--brand-lime)');
    expect(palette(Swal.getPopup(), '--swal2-confirm-button-color')).toBe('var(--brand-forest)');
    Swal.clickConfirm();
    await expect(alert).resolves.toMatchObject({ isConfirmed: true });
  });

  it('uses a neutral cancel button and preserves cancel behavior with a custom popup class', async () => {
    const alert = showConfirmAlert('Confirm', document.body, {
      customClass: { popup: 'font-sans rounded-2xl' },
      confirmButtonText: 'Continue',
    });
    installTheme();
    expect(Swal.getPopup().classList.contains('rounded-2xl')).toBe(true);
    expect(Swal.getConfirmButton().textContent).toBe('Continue');
    expect(Swal.getCancelButton().style.getPropertyValue('--swal2-cancel-button-background-color')).toBe('');
    expect(palette(Swal.getPopup(), '--swal2-cancel-button-background-color')).toBe('var(--secondary)');
    expect(palette(Swal.getPopup(), '--swal2-cancel-button-color')).toBe('var(--secondary-foreground)');
    Swal.clickCancel();
    await expect(alert).resolves.toBe(false);
  });

  it('styles destructive confirmation with its own background and foreground', async () => {
    const alert = confirmDeleteAlert();
    installTheme();
    const confirm = Swal.getConfirmButton();
    expect(Swal.getIcon().classList.contains('swal2-warning')).toBe(true);
    expect(confirm.classList.contains('swal2-danger-confirm')).toBe(true);
    expect(palette(confirm, '--swal2-confirm-button-background-color')).toBe('var(--destructive)');
    expect(palette(confirm, '--swal2-confirm-button-color')).toBe('var(--destructive-foreground)');
    Swal.clickConfirm();
    await expect(alert).resolves.toBe(true);
  });
});
