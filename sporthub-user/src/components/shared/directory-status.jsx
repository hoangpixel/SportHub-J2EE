import SweetNotice from '@/components/shared/sweet-notice';
export function DirectoryStatus({ resource, emptyMessage }) {
  if (resource.loading) return <p role="status">Đang tải dữ liệu...</p>;
  if (resource.error)
    return (
      <SweetNotice>
        <p>{resource.error}</p>
        <button type="button" onClick={resource.retry} className="cursor-pointer underline">
          Thử lại
        </button>
      </SweetNotice>
    );
  return resource.data.length === 0 ? <p>{emptyMessage}</p> : null;
}
