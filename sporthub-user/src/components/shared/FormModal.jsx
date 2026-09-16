import React, { useState, useEffect } from 'react';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogFooter,
} from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import { Label } from '@/components/ui/label';
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select';

/**
 * Reusable Form Modal for Add and Edit operations across all entities (Venue, Court, User, Sport...)
 * 
 * @param {boolean} isOpen - Controls modal visibility
 * @param {function} onClose - Callback to close modal
 * @param {string} title - Title of the modal (e.g. "Địa điểm", "Sân thi đấu")
 * @param {object} initialValues - Object containing field data (if null/empty -> Add mode, else -> Edit mode)
 * @param {Array} fields - Definition of form fields: [{ name, label, type, required, options, placeholder }]
 * @param {function} onSubmit - Callback when form is submitted (formData, isEdit)
 * @param {boolean} isLoading - Loading state during API submission
 */
export const FormModal = ({
  isOpen,
  onClose,
  title,
  initialValues = null,
  fields = [],
  onSubmit,
  isLoading = false,
}) => {
  const [formData, setFormData] = useState({});
  const [errors, setErrors] = useState({});
  const isEditMode = Boolean(initialValues && initialValues.id);

  useEffect(() => {
    if (initialValues) {
      setFormData(initialValues);
    } else {
      const defaultState = {};
      fields.forEach((field) => {
        defaultState[field.name] = field.defaultValue !== undefined ? field.defaultValue : '';
      });
      setFormData(defaultState);
    }
    setErrors({});
  }, [initialValues, isOpen, fields]);

  const handleChange = (name, value) => {
    setFormData((prev) => ({ ...prev, [name]: value }));
    if (errors[name]) {
      setErrors((prev) => ({ ...prev, [name]: null }));
    }
  };

  const validate = () => {
    const newErrors = {};
    fields.forEach((field) => {
      if (field.required && (!formData[field.name] || String(formData[field.name]).trim() === '')) {
        newErrors[field.name] = ${field.label} không được để trống;
      }
    });
    setErrors(newErrors);
    return Object.keys(newErrors).length === 0;
  };

  const handleSubmit = (e) => {
    e.preventDefault();
    if (!validate()) return;
    onSubmit(formData, isEditMode);
  };

  return (
    <Dialog open={isOpen} onOpenChange={onClose}>
      <DialogContent className="sm:max-w-[550px] max-h-[90vh] overflow-y-auto">
        <DialogHeader>
          <DialogTitle className="text-xl font-bold text-slate-800">
            {isEditMode ? Chỉnh sửa  : Thêm mới }
          </DialogTitle>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4 py-2">
          {fields.map((field) => {
            const value = formData[field.name] !== undefined ? formData[field.name] : '';
            const errorMsg = errors[field.name];

            return (
              <div key={field.name} className="space-y-1.5">
                <Label htmlFor={field.name} className="text-sm font-semibold text-slate-700">
                  {field.label} {field.required && <span className="text-red-500">*</span>}
                </Label>

                {field.type === 'textarea' ? (
                  <Textarea
                    id={field.name}
                    value={value}
                    onChange={(e) => handleChange(field.name, e.target.value)}
                    placeholder={field.placeholder || Nhập }
                    rows={field.rows || 3}
                  />
                ) : field.type === 'select' ? (
                  <Select
                    value={String(value)}
                    onValueChange={(val) => handleChange(field.name, val)}
                  >
                    <SelectTrigger>
                      <SelectValue placeholder={field.placeholder || Chọn } />
                    </SelectTrigger>
                    <SelectContent>
                      {field.options?.map((opt) => (
                        <SelectItem key={opt.value} value={String(opt.value)}>
                          {opt.label}
                        </SelectItem>
                      ))}
                    </SelectContent>
                  </Select>
                ) : (
                  <Input
                    id={field.name}
                    type={field.type || 'text'}
                    value={value}
                    onChange={(e) => handleChange(field.name, e.target.value)}
                    placeholder={field.placeholder || Nhập }
                  />
                )}

                {errorMsg && <p className="text-xs text-red-500">{errorMsg}</p>}
              </div>
            );
          })}

          <DialogFooter className="pt-4 border-t mt-6">
            <Button type="button" variant="outline" onClick={onClose} disabled={isLoading}>
              Hủy
            </Button>
            <Button type="submit" disabled={isLoading} className="bg-emerald-600 hover:bg-emerald-700 text-white">
              {isLoading ? 'Đang lưu...' : isEditMode ? 'Cập nhật' : 'Tạo mới'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
};
