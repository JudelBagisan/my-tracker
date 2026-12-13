-- F28. Category and expense cascades can run in either order during account removal.
-- Validate category integrity after the entire cascade. No category deletion cascades to items.
alter table public.expense_items alter constraint expense_items_category_id_book_id_fkey
    deferrable initially deferred;
