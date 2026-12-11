-- Ejecuta este SQL en Supabase > SQL Editor.
create table if not exists public.saved_links (
  code text primary key,
  url text not null,
  created_at timestamptz not null default now(),
  constraint code_format check (code ~ '^[A-Za-z0-9_-]{1,32}$'),
  constraint url_format check (url ~* '^https?://')
);

alter table public.saved_links enable row level security;

grant usage on schema public to anon, authenticated;
revoke select, delete on table public.saved_links from public, anon, authenticated;
grant insert on table public.saved_links to anon, authenticated;

-- La app solo puede obtener un enlace mediante su código, no listar la tabla.
drop policy if exists "Public can read links" on public.saved_links;
drop policy if exists "Public can add links" on public.saved_links;
drop policy if exists "Public can delete links" on public.saved_links;
create policy "Public can add links" on public.saved_links
  for insert to anon, authenticated with check (true);

-- Endpoint de búsqueda por código. La app no obtiene una lista de enlaces.
create or replace function public.find_saved_link(p_code text)
returns table(code text, url text)
language sql
stable
security definer
set search_path = ''
as $$
  select saved.code, saved.url
  from public.saved_links as saved
  where saved.code = p_code
  limit 1;
$$;

revoke all on function public.find_saved_link(text) from public;
grant execute on function public.find_saved_link(text) to anon, authenticated;
