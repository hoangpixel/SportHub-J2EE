export function DirectoryStatus({ resource, emptyMessage }) {
  if (resource.loading) return <p role="status">Đang tải dữ liệu...</p>;
  if (resource.error) return <div role="alert" className="space-y-2"><p>{resource.error}</p>
    <button type="button" onClick={resource.retry} className="cursor-pointer underline">Thử lại</button>
  </div>;
  return resource.data.length === 0 ? <p>{emptyMessage}</p> : null;
}
