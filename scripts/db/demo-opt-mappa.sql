-- Dati sintetici aggiuntivi per il database della demo di coordinamento.
begin;

do $$
begin
    if not exists (select 1 from utenze_account
                   where email = 'banco@picus.test' and ruolo = 'BANCO' and stato = 'ATTIVO') then
        raise exception 'Avvia prima la demo PICUS con l''account Banco di prova';
    end if;

    if (select count(*) from information_schema.columns
        where table_schema = current_schema() and table_name = 'catalogo_comuni'
          and column_name in ('codice_istat', 'sigla_provincia')) <> 2 then
        raise exception 'La fixture richiede il catalogo dei comuni campani migrato';
    end if;

    if not exists (select 1 from catalogo_misure where codice = 'M01' and attiva) then
        raise exception 'La misura M01 deve essere attiva';
    end if;
end $$;

-- Una OPT per comune. I capoluoghi hanno precedenza e la selezione delle altre sedi è stabile.
create temporary table opt_mappa_campania on commit drop as
with quote_provinciali (sigla, totale) as (
    values ('AV', 97), ('BN', 64), ('CE', 85), ('NA', 75), ('SA', 129)
), comuni_ordinati as (
    select c.codice, c.nome, c.codice_istat, q.sigla, q.totale,
           row_number() over (
               partition by q.sigla
               order by case when c.nome in ('Avellino', 'Benevento', 'Caserta', 'Napoli', 'Salerno')
                             then 0 else 1 end,
                        sha256(convert_to('picus-opt-mappa-2026:' || c.codice_istat, 'UTF8')),
                        c.codice_istat
           ) as posizione
    from catalogo_comuni c
    join quote_provinciali q on q.sigla = c.sigla_provincia
    where c.codice_istat is not null
), comuni_scelti as (
    select codice, nome, row_number() over (order by sigla, codice_istat) as numero
    from comuni_ordinati
    where posizione <= totale
)
select 'OPT-MAPPA-' || lpad(numero::text, 3, '0') as codice,
       'OPT sintetica ' || lpad(numero::text, 3, '0') || ' – ' || nome as nome,
       codice as comune,
       '99125000' || lpad(numero::text, 3, '0') as codice_fiscale,
       'opt-mappa-' || lpad(numero::text, 3, '0') || '@example.invalid' as email,
       'M' || lpad(((numero - 1) % 11 + 2)::text, 2, '0') as misura_aggiuntiva,
       (numero - 1) % 3 = 0 as professionista
from comuni_scelti;

do $$
begin
    if (select count(*) from opt_mappa_campania) <> 450 then
        raise exception 'Il catalogo non contiene abbastanza comuni nelle cinque province';
    end if;
end $$;

insert into utenze_account (id, email, nome, ruolo, stato)
select gen_random_uuid(), email, nome, 'OPT', 'ATTIVO' from opt_mappa_campania
on conflict (email) do nothing;

insert into utenze_profili_opt (account_id, codice_struttura, comune_codice, codice_fiscale)
select a.id, f.codice, f.comune, f.codice_fiscale
from opt_mappa_campania f
join utenze_account a on a.email = f.email and a.nome = f.nome
where a.ruolo = 'OPT' and a.stato in ('ATTIVO', 'IN_ATTESA_DI_ATTIVAZIONE')
on conflict (account_id) do nothing;

do $$
begin
    if (select count(*) from opt_mappa_campania f
        join utenze_account a on a.email = f.email and a.nome = f.nome
        join utenze_profili_opt p on p.account_id = a.id and p.codice_struttura = f.codice
             and p.comune_codice = f.comune and p.codice_fiscale = f.codice_fiscale
        where a.ruolo = 'OPT' and a.stato in ('ATTIVO', 'IN_ATTESA_DI_ATTIVAZIONE')) <> 450 then
        raise exception 'Una OPT della fixture coincide con dati diversi o con un account revocato';
    end if;
end $$;

update utenze_account a
set stato = 'ATTIVO'
from opt_mappa_campania f
where a.email = f.email and a.stato = 'IN_ATTESA_DI_ATTIVAZIONE';

insert into catalogo_offerte_opt (opt_id, misura_id, tramite_professionista, attiva)
select a.id, m.id, f.professionista, true
from opt_mappa_campania f
join utenze_account a on a.email = f.email
join catalogo_misure m on m.attiva and m.codice in ('M01', f.misura_aggiuntiva)
on conflict (opt_id, misura_id) do update
set tramite_professionista = excluded.tramite_professionista, attiva = true;

commit;
