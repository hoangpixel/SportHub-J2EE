import { fireEvent, screen, waitFor } from '@testing-library/react';

export async function openDropdown(trigger) {
  await waitFor(() => {
    if (trigger.disabled) throw new Error('Dropdown is disabled');
  });
  if (trigger.getAttribute('aria-expanded') !== 'true') fireEvent.click(trigger);
}

export async function chooseDropdownOption(trigger, value) {
  await openDropdown(trigger);
  const option = await waitFor(() => {
    const matching = screen
      .getAllByRole('option')
      .find((item) => item.dataset.optionValue === String(value));
    if (!matching) throw new Error(`Missing dropdown option: ${value}`);
    return matching;
  });
  fireEvent.click(option);
}

export async function findDropdownOption(trigger, name) {
  await openDropdown(trigger);
  return screen.findByRole('option', { name });
}

export async function changeFormField(control, value) {
  if (control.tagName === 'BUTTON' && control.getAttribute('role') === 'combobox') {
    await chooseDropdownOption(control, value);
  } else {
    fireEvent.change(control, { target: { value } });
  }
}
