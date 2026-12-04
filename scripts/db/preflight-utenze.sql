-- Controllo in sola lettura prima dell'aggiornamento a V43, utilizzabile da V1 a V42.
-- Eseguire su uno snapshot prima dell'upgrade, poi a scritture sospese.
-- Non usa metacomandi di psql: funziona con qualsiasi client SQL.

-- Account con indirizzi email che differiscono solo per maiuscole e minuscole (incompatibili con V43).
select lower(a.email) as indirizzo, a.id as account_id, a.email, a.nome, a.ruolo, a.stato
from utenze_account a
where lower(a.email) in (
    select lower(email) from utenze_account group by lower(email) having count(*) > 1
)
order by lower(a.email), a.id;

-- Righe che fanno riferimento a ciascuno di questi account, per tabella e colonna. Le tabelle sono lette dalle
-- chiavi esterne verso utenze_account, quindi l'elenco segue la versione dello schema.
with in_conflitto as (
    select id from utenze_account
    where lower(email) in (select lower(email) from utenze_account group by lower(email) having count(*) > 1)
), chiavi as (
    select c.conrelid::regclass::text as tabella, a.attname::text as colonna
    from pg_constraint c
    join pg_attribute a on a.attrelid = c.conrelid and a.attnum = c.conkey[1]
    where c.contype = 'f' and c.confrelid = 'utenze_account'::regclass and cardinality(c.conkey) = 1
)
select x.id as account_id, k.tabella, k.colonna, r.righe
from in_conflitto x
cross join chiavi k
cross join lateral (
    select (xpath('/row/righe/text()', query_to_xml(
        format('select count(*) as righe from %s where %I = %L', k.tabella, k.colonna, x.id),
        false, true, '')))[1]::text::bigint as righe
) r
where r.righe > 0
order by x.id, k.tabella, k.colonna;
