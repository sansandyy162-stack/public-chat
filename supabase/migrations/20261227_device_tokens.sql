-- Token FCM perangkat untuk push notifikasi APK Kotlin Private Chat.
-- Jalankan sekali di Supabase Dashboard > SQL Editor (aman dijalankan ulang).
--
-- APK menyimpan token-nya sendiri lewat REST (upsert on_conflict=token);
-- Edge Function send-push-notification membaca token penerima memakai
-- service_role (melewati RLS). Pengguna biasa hanya boleh menyentuh
-- token miliknya sendiri.

create table if not exists public.device_tokens (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users (id) on delete cascade,
  token text not null unique,
  platform text not null default 'android',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create index if not exists device_tokens_user_id_idx
  on public.device_tokens (user_id);

alter table public.device_tokens enable row level security;

drop policy if exists "device_tokens_select_own" on public.device_tokens;
create policy "device_tokens_select_own"
  on public.device_tokens for select
  to authenticated
  using (auth.uid() = user_id);

drop policy if exists "device_tokens_insert_own" on public.device_tokens;
create policy "device_tokens_insert_own"
  on public.device_tokens for insert
  to authenticated
  with check (auth.uid() = user_id);

drop policy if exists "device_tokens_update_own" on public.device_tokens;
create policy "device_tokens_update_own"
  on public.device_tokens for update
  to authenticated
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

drop policy if exists "device_tokens_delete_own" on public.device_tokens;
create policy "device_tokens_delete_own"
  on public.device_tokens for delete
  to authenticated
  using (auth.uid() = user_id);
