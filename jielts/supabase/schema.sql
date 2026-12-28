-- Already applied to project And-app
create table public.jielts_users(
 id uuid primary key default auth.uid() references auth.users on delete cascade,
 name text not null check (char_length(name) between 1 and 40),
 data jsonb not null default '{"history":[]}' check (pg_column_size(data) < 60000),
 updated_at timestamptz not null default now());
alter table public.jielts_users enable row level security;
create policy jielts_own on public.jielts_users for all to authenticated using (id = auth.uid()) with check (id = auth.uid());
