import { useEffect, useMemo, useRef, useState } from "react";
import { Combobox } from "@base-ui/react/combobox";
import { Check, ChevronDown, Search } from "lucide-react";
const labels = { OPEN: "Đang hỗ trợ", RESOLVED: "Đã xử lý", CLOSED: "Đã đóng" };
const colors = {
  OPEN: "bg-primary/10 text-primary",
  RESOLVED: "bg-amber-500/10 text-amber-700 dark:text-amber-400",
  CLOSED: "bg-muted text-muted-foreground",
};
const normalize = (text) =>
  text
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/đ/g, "d")
    .replace(/Đ/g, "D")
    .toLowerCase();
const name = (conversation) =>
  conversation ? "#" + conversation.id + " · " + conversation.subject : "";
export default function SupportHistorySelect({
  items,
  value,
  onChange,
  onLoadMore,
  hasMore,
  disabled,
  newMode,
}) {
  const [open, setOpen] = useState(false),
    [query, setQuery] = useState(""),
    [loading, setLoading] = useState(false),
    [error, setError] = useState("");
  const fetching = useRef(false),
    mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);
  const known = useMemo(
    () =>
      value && !items.some((c) => c.id === value.id)
        ? [value, ...items]
        : items,
    [items, value],
  );
  const filtered = useMemo(() => {
    const keyword = normalize(query.trim());
    return known.filter((c) =>
      normalize(name(c) + " " + (labels[c.status] || "")).includes(keyword),
    );
  }, [known, query]);
  const loadMore = async () => {
    if (!hasMore || fetching.current || disabled) return;
    fetching.current = true;
    setLoading(true);
    setError("");
    try {
      await onLoadMore();
    } catch (e) {
      if (mounted.current)
        setError(e.response?.data?.message || "Không thể tải thêm lịch sử.");
    } finally {
      fetching.current = false;
      if (mounted.current) setLoading(false);
    }
  };
  // A search for an older conversation continues through pages until a match is found.
  useEffect(() => {
    if (
      open &&
      query.trim() &&
      !filtered.length &&
      hasMore &&
      !loading &&
      !error
    )
      loadMore();
  }, [open, query, filtered.length, hasMore, loading, error, onLoadMore]);
  return (
    <Combobox.Root
      items={known}
      filteredItems={filtered}
      filter={null}
      value={value}
      onValueChange={(c) => {
        if (c) onChange(c);
      }}
      itemToStringLabel={name}
      isItemEqualToValue={(a, b) => a?.id === b?.id}
      disabled={disabled}
      open={open}
      onOpenChange={(next, details) => {
        setOpen(next);
        if (next) {
          setQuery("");
          setError("");
        }
      }}
      inputValue={query}
      onInputValueChange={(next, details) => {
        if (
          details.reason === "input-change" ||
          details.reason === "input-clear"
        ) {
          setQuery(next);
          setError("");
        }
      }}
    >
      <Combobox.Trigger
        id="support-history"
        aria-label="Lịch sử hội thoại"
        className="flex w-full min-w-0 items-center justify-between gap-2 rounded-xl border border-input bg-background px-3 py-2.5 text-left text-xs outline-none transition-colors hover:border-primary/50 focus:ring-2 focus:ring-primary disabled:opacity-50"
      >
        <span
          className={
            value
              ? "min-w-0 truncate font-semibold"
              : "min-w-0 truncate text-muted-foreground"
          }
        >
          <Combobox.Value
            placeholder={newMode ? "Đang tạo yêu cầu mới" : "Chọn hội thoại"}
          />
        </span>
        <ChevronDown className="size-4 shrink-0 text-muted-foreground" />
      </Combobox.Trigger>
      <Combobox.Portal>
        <Combobox.Positioner
          sideOffset={6}
          align="start"
          className="z-[100] max-w-[calc(100vw-1.5rem)]"
        >
          <Combobox.Popup className="w-[var(--anchor-width)] overflow-hidden rounded-xl border border-border bg-popover text-popover-foreground shadow-xl outline-none">
            <div className="flex items-center gap-2 border-b border-border px-3 py-2">
              <Search className="size-4 shrink-0 text-muted-foreground" />
              <Combobox.Input
                aria-label="Tìm hội thoại"
                placeholder="Tìm chủ đề, mã hoặc trạng thái..."
                className="w-full min-w-0 bg-transparent py-1 text-xs outline-none"
              />
            </div>
            <Combobox.List
              className="max-h-56 overflow-y-auto p-1"
              onScroll={(e) => {
                const list = e.currentTarget;
                if (list.scrollHeight - list.scrollTop - list.clientHeight < 40)
                  loadMore();
              }}
            >
              {(c) => (
                <Combobox.Item
                  key={c.id}
                  value={c}
                  className="flex cursor-pointer items-center justify-between gap-2 rounded-lg px-3 py-2 text-xs outline-none data-highlighted:bg-primary/10 data-selected:bg-primary/10"
                >
                  <span className="min-w-0 flex-1">
                    <span className="block truncate font-semibold">
                      {name(c)}
                    </span>
                    <span className="mt-1 flex flex-wrap items-center gap-2">
                      <span
                        className={
                          "rounded-full px-2 py-0.5 text-[10px] " +
                          (colors[c.status] || colors.CLOSED)
                        }
                      >
                        {labels[c.status]}
                      </span>
                      <span className="text-[10px] text-muted-foreground">
                        {c.lastMessageAt
                          ? new Date(c.lastMessageAt).toLocaleString("vi-VN", {
                              hour: "2-digit",
                              minute: "2-digit",
                              day: "2-digit",
                              month: "2-digit",
                            })
                          : ""}
                      </span>
                    </span>
                  </span>
                  <Combobox.ItemIndicator>
                    <Check className="size-4 shrink-0 text-primary" />
                  </Combobox.ItemIndicator>
                </Combobox.Item>
              )}
            </Combobox.List>
            <Combobox.Status className="px-3 text-xs text-muted-foreground">
              {loading
                ? "Đang tải lịch sử..."
                : error ||
                  (!filtered.length ? "Không tìm thấy hội thoại." : "")}
            </Combobox.Status>
            {hasMore && (
              <button
                type="button"
                onClick={loadMore}
                disabled={loading}
                className="w-full border-t border-border px-3 py-2 text-xs font-medium text-primary hover:bg-muted disabled:opacity-50"
              >
                {loading ? "Đang tải..." : "Tải thêm hội thoại"}
              </button>
            )}
          </Combobox.Popup>
        </Combobox.Positioner>
      </Combobox.Portal>
    </Combobox.Root>
  );
}
