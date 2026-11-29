import { useEffect, useMemo, useRef, useState } from "react";
import { Combobox } from "@base-ui/react/combobox";
import { Check, ChevronDown, Search } from "lucide-react";
import { searchSupportCustomers } from "@/services/supportService";
const name = (user) => user?.fullName?.trim() || user?.username || "";
export default function SupportCustomerSelect({
  value,
  onChange,
  disabled,
  portalContainer,
}) {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [page, setPage] = useState(0);
  const [customers, setCustomers] = useState([]);
  const [more, setMore] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const request = useRef(0),
    paging = useRef(false);
  useEffect(() => {
    if (!open) return;
    const id = ++request.current;
    const abort = new AbortController();
    setLoading(true);
    paging.current = true;
    setError("");
    const timer = setTimeout(
      async () => {
        try {
          const { data } = await searchSupportCustomers(
            query,
            page,
            10,
            abort.signal,
          );
          if (id !== request.current || abort.signal.aborted) return;
          setCustomers((prev) =>
            page === 0
              ? data.content || []
              : [
                  ...new Map(
                    [...prev, ...(data.content || [])].map((c) => [c.id, c]),
                  ).values(),
                ],
          );
          setMore(!data.last);
        } catch (e) {
          if (!abort.signal.aborted)
            setError(e.response?.data?.message || "Không thể tìm khách hàng.");
        } finally {
          if (id === request.current && !abort.signal.aborted) {
            setLoading(false);
            paging.current = false;
          }
        }
      },
      page === 0 ? 300 : 0,
    );
    return () => {
      clearTimeout(timer);
      abort.abort();
    };
  }, [open, query, page]);
  const items = useMemo(
    () =>
      value && !customers.some((c) => c.id === value.id)
        ? [value, ...customers]
        : customers,
    [customers, value],
  );
  const loadMore = () => {
    if (more && !loading && !paging.current) {
      paging.current = true;
      setPage((p) => p + 1);
    }
  };
  return (
    <Combobox.Root
      items={items}
      filteredItems={customers}
      filter={null}
      value={value}
      onValueChange={onChange}
      itemToStringLabel={name}
      isItemEqualToValue={(a, b) => a?.id === b?.id}
      open={open}
      onOpenChange={(next) => {
        setOpen(next);
        if (next) {
          setQuery("");
          setPage(0);
          setCustomers([]);
          setMore(false);
        }
      }}
      inputValue={query}
      onInputValueChange={(next, details) => {
        if (
          details.reason === "input-change" ||
          details.reason === "input-clear"
        ) {
          paging.current = true;
          setQuery(next);
          setPage(0);
          setCustomers([]);
          setMore(false);
        }
      }}
      disabled={disabled}
    >
      <Combobox.Label className="mb-1 block text-sm font-semibold">
        Khách hàng
      </Combobox.Label>
      <Combobox.Trigger className="flex w-full min-w-0 items-center justify-between gap-2 rounded-lg border border-input bg-background px-3 py-2.5 text-left text-sm outline-none focus:ring-2 focus:ring-primary disabled:opacity-50">
        <span className={value ? "truncate" : "truncate text-muted-foreground"}>
          <Combobox.Value placeholder="Chọn hoặc tìm khách hàng" />
        </span>
        <ChevronDown className="size-4 shrink-0 text-muted-foreground" />
      </Combobox.Trigger>
      <Combobox.Portal container={portalContainer}>
        <Combobox.Positioner
          sideOffset={4}
          align="start"
          className="z-[100] max-w-[calc(100vw-2rem)]"
        >
          <Combobox.Popup
            data-slot="support-customer-popup"
            className="w-[var(--anchor-width)] overflow-hidden rounded-xl border border-border bg-popover text-popover-foreground shadow-lg outline-none"
          >
            <div className="flex items-center gap-2 border-b border-border px-3 py-2">
              <Search className="size-4 shrink-0 text-muted-foreground" />
              <Combobox.Input
                aria-label="Tìm khách hàng"
                placeholder="Tên, username hoặc email..."
                className="w-full min-w-0 bg-transparent py-1 text-sm outline-none"
              />
            </div>
            <Combobox.List
              className="max-h-52 overflow-y-auto p-1"
              onScroll={(e) => {
                if (
                  e.currentTarget.scrollHeight -
                    e.currentTarget.scrollTop -
                    e.currentTarget.clientHeight <
                  40
                )
                  loadMore();
              }}
            >
              {(c) => (
                <Combobox.Item
                  key={c.id}
                  value={c}
                  className="flex cursor-pointer items-center justify-between gap-2 rounded-lg px-3 py-2 text-sm outline-none data-highlighted:bg-primary/10 data-selected:bg-primary/10"
                >
                  <span className="min-w-0">
                    <span className="block truncate font-medium">
                      {name(c)}
                    </span>
                    <span className="text-[11px] text-muted-foreground">
                      Khách hàng #{c.id}
                    </span>
                  </span>
                  <Combobox.ItemIndicator>
                    <Check className="size-4 text-primary" />
                  </Combobox.ItemIndicator>
                </Combobox.Item>
              )}
            </Combobox.List>
            <Combobox.Status className="px-3 text-xs text-muted-foreground">
              {loading
                ? "Đang tìm khách hàng..."
                : error ||
                  (!customers.length
                    ? "Không có khách hàng trong phạm vi được cấp."
                    : "")}
            </Combobox.Status>
            {more && (
              <button
                type="button"
                disabled={loading}
                onClick={loadMore}
                className="w-full border-t border-border px-3 py-2 text-xs text-primary hover:bg-muted disabled:opacity-50"
              >
                {loading ? "Đang tải..." : "Tải thêm khách hàng"}
              </button>
            )}
          </Combobox.Popup>
        </Combobox.Positioner>
      </Combobox.Portal>
    </Combobox.Root>
  );
}
