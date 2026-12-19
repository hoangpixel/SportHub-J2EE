import CrudFormDialog from '@/components/shared/crud-form-dialog';
import { FileText } from 'lucide-react';
import '@/admin/pages/contracts.css';

export default function ContractFormDialog({
  className = '',
  contentClassName = '',
  description,
  headerIcon,
  ...props
}) {
  return (
    <CrudFormDialog
      {...props}
      lockFieldsWhileBusy
      headerIcon={headerIcon || <FileText size={22} />}
      description={
        description ||
        'Kiểm tra thông tin trước khi xác nhận. Các trường bắt buộc cần được điền đầy đủ.'
      }
      className={`contract-form ${className}`}
      contentClassName={`contract-crud-dialog ${contentClassName}`}
    />
  );
}
export function ContractFormGroup({ title, description }) {
  return (
    <div className="contract-form-group">
      <h3>{title}</h3>
      {description && <p>{description}</p>}
    </div>
  );
}
