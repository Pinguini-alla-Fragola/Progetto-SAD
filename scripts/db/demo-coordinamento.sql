-- Dati sintetici per il progetto Compose picus-demo-coordinamento. Eseguire con psql e ON_ERROR_STOP.
-- Si applicano una sola volta per volume: i riavvii conservano le modifiche fatte durante le prove.
begin;
select pg_advisory_xact_lock(250, 230000);

-- Le versioni senza marcatore applicavano la fixture a ogni avvio: lasciavano sempre un'offerta di OPT B e le
-- misure dell'operatore demo, righe che PICUS disattiva ma non cancella. Su un volume nuovo non esistono, perché
-- gli account demo nascono senza e la simulazione Campania non tocca questi due account. Il riconoscimento non
-- guarda il codice della misura, che il Banco può cambiare: un volume con quelle righe e senza marcatore è già
-- inizializzato, si registra il passaggio e si conservano codici e valori scelti durante le prove.
with stato as (
    select not exists (select 1 from picus_demo.fixture where nome = 'coordinamento-v1') as senza_marcatore,
           exists (select 1 from catalogo_offerte_opt o
                   join utenze_account a on a.id = o.opt_id and a.email = 'opt-b@picus.test' and a.ruolo = 'OPT')
           or exists (select 1 from utenze_operatori_misure om
                      join utenze_account a on a.id = om.account_id
                                           and a.email = 'operatore@picus.test' and a.ruolo = 'OPERATORE')
               as gia_inizializzato
)
select senza_marcatore and not gia_inizializzato as carica_coordinamento,
       senza_marcatore and gia_inizializzato as registra_volume_esistente
from stato \gset

\if :carica_coordinamento
do $$
begin
    if (select count(*) from utenze_account where stato = 'ATTIVO' and
        ((email = 'banco@picus.test' and ruolo = 'BANCO') or
         (email in ('opt-a@picus.test', 'opt-b@picus.test') and ruolo = 'OPT') or
         (email = 'operatore@picus.test' and ruolo = 'OPERATORE'))) <> 4
        or not exists (select 1 from utenze_profili_opt p join utenze_account a on a.id = p.account_id
                       where a.email = 'opt-b@picus.test')
        or not exists (select 1 from utenze_profili_operatore p join utenze_account a on a.id = p.account_id
                       where a.email = 'operatore@picus.test') then
        raise exception 'Fixture disponibile solo con gli account e i profili demo attivi';
    end if;

    if (select count(*) from catalogo_misure where codice in ('M01', 'M04') and attiva) <> 2 then
        raise exception 'La demo richiede le misure M01 e M04 attive';
    end if;
end $$;

insert into catalogo_offerte_opt (opt_id, misura_id, tramite_professionista, attiva)
select a.id, m.id, false, true from utenze_account a cross join catalogo_misure m
where a.email = 'opt-b@picus.test' and a.ruolo = 'OPT' and m.codice = 'M01'
on conflict (opt_id, misura_id) do update set attiva = true, tramite_professionista = false;

insert into utenze_operatori_misure (account_id, misura_id)
select a.id, m.id from utenze_account a cross join catalogo_misure m
where a.email = 'operatore@picus.test' and a.ruolo = 'OPERATORE' and m.codice in ('M01', 'M04')
on conflict (account_id, misura_id) do nothing;

update utenze_profili_operatore set centro_picus = true
where account_id in (select id from utenze_account where email = 'operatore@picus.test' and ruolo = 'OPERATORE');

update catalogo_misure set erogabile_a_distanza = true where codice = 'M04';

insert into picus_demo.fixture (nome) values ('coordinamento-v1');
\elif :registra_volume_esistente
\echo Volume gia inizializzato da una versione precedente: dati della demo di coordinamento conservati.
insert into picus_demo.fixture (nome) values ('coordinamento-v1');
\else
\echo Dati della demo di coordinamento gia caricati in questo volume.
\endif
commit;
