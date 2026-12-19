import NativeSearchableSelect from './native-searchable-select';
import { banks } from '@/services/banks';

export default function BankSelect({ value = '', valueType = 'bin', ...props }) {
  const bankValue = (bank) => (valueType === 'name' ? bank.name : bank.bin);
  const saved = String(value ?? '');
  const legacy = saved && !banks.some((bank) => bankValue(bank) === saved);

  return (
    <NativeSearchableSelect {...props} value={saved} searchLabel="Tìm ngân hàng">
      <option value="" disabled>Chọn ngân hàng</option>
      {legacy && <option value={saved}>{saved} · Đang lưu</option>}
      {banks.map((bank) => (
        <option
          key={bank.bin}
          value={bankValue(bank)}
          data-search={`${bank.name} ${bank.fullName} ${bank.code} ${bank.bin}`}
        >
          {bank.name} — {bank.fullName}
        </option>
      ))}
    </NativeSearchableSelect>
  );
}
