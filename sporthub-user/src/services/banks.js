// Transfer-supported banks from https://api.vietqr.io/v2/banks, retrieved 2026-12-03.
// Keep this catalog local so choosing a bank does not depend on a third-party request at runtime.
import catalog from './vietqr-banks.json';
export const banks=catalog;
export const bankName=bin=>banks.find(bank=>bank.bin===String(bin))?.name||`Ngân hàng (BIN ${bin})`;
export const bankSearchText=value=>String(value).normalize('NFD').replace(/[\u0300-\u036f]/g,'').replace(/đ/g,'d').replace(/Đ/g,'D').toLowerCase();
