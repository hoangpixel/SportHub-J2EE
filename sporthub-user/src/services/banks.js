

import catalog from './vietqr-banks.json';
export const banks = catalog;
export const bankName = (bin) =>
  banks.find((bank) => bank.bin === String(bin))?.name || `Ngân hàng (BIN ${bin})`;
