-- Sedi e foto delle OPT demo. Lo script Python fornisce demo_strade e demo_foto.
begin;
select pg_advisory_xact_lock(250, 230000);
select not exists (
    select 1 from picus_demo.fixture where nome = 'profili-opt-campania-v1'
) as carica_profili \gset

\if :carica_profili
create temporary table demo_profili on commit drop as
with identita as (
    select n as numero, 'opt-mappa-' || lpad(n::text, 3, '0') || '@example.invalid' as email,
           'OPT-MAPPA-' || lpad(n::text, 3, '0') as codice_struttura,
           '99125000' || lpad(n::text, 3, '0') as codice_fiscale
    from generate_series(1, 450) n
    union all values (451, 'opt-a@picus.test', 'OPT-01', '00000000001'),
                     (452, 'opt-b@picus.test', 'OPT-02', '00000000002')
), profili as (
    select p.account_id, p.comune_codice, f.numero
    from identita f
    join utenze_account a on a.email = f.email and a.ruolo = 'OPT'
    join utenze_profili_opt p on p.account_id = a.id
        and p.codice_struttura = f.codice_struttura and p.codice_fiscale = f.codice_fiscale
    order by p.account_id
    for update of p
)
select p.account_id, c.codice_istat, p.numero,
       row_number() over (partition by p.comune_codice order by p.numero) - 1 as indice_sede
from profili p join catalogo_comuni c on c.codice = p.comune_codice;

with disponibilita as (
    select istat, count(*) as numero_strade from demo_strade group by istat
)
update utenze_profili_opt p
set sede_indirizzo = s.indirizzo, sede_latitudine = s.latitudine, sede_longitudine = s.longitudine
from demo_profili d
join disponibilita v on v.istat = d.codice_istat
join demo_strade s on s.istat = v.istat and s.slot = 1 + d.indice_sede % v.numero_strade
where p.account_id = d.account_id and p.sede_indirizzo is null;

with foto_inserite as (
    insert into utenze_foto_opt (account_id, tipo_mime, contenuto)
    select d.account_id, 'image/jpeg', f.contenuto
    from demo_profili d
    join utenze_profili_opt p on p.account_id = d.account_id
    join demo_foto f on f.numero = 1 + (d.numero - 1) % 5
    where p.foto_versione is null
    on conflict (account_id) do nothing
    returning account_id
)
update utenze_profili_opt p
set foto_versione = (extract(epoch from current_timestamp) * 1000)::bigint
from foto_inserite f where p.account_id = f.account_id;

insert into picus_demo.fixture (nome) values ('profili-opt-campania-v1');
\endif
commit;
