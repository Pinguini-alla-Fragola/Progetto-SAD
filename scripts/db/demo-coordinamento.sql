-- Dati sintetici per il progetto Compose picus-demo-coordinamento. Eseguire con psql e ON_ERROR_STOP.
-- Il coordinamento si inizializza una volta per volume; il controllo degli orari conserva le fasce già salvate.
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

with inserita as (
    insert into catalogo_offerte_opt (opt_id, misura_id, tramite_professionista, attiva)
    select a.id, m.id, false, true from utenze_account a cross join catalogo_misure m
    where a.email = 'opt-b@picus.test' and a.ruolo = 'OPT' and m.codice = 'M01'
    on conflict (opt_id, misura_id) do nothing
    returning opt_id, misura_id
)
insert into picus_demo.offerte_fixture (fixture, opt_id, misura_id, codice_seme)
select 'coordinamento-v1', opt_id, misura_id, 'M01' from inserita;

do $$
begin
    if not exists (select 1 from picus_demo.offerte_fixture where fixture = 'coordinamento-v1') then
        raise exception 'Offerta di OPT B già presente senza un’origine verificabile';
    end if;
end $$;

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

select not :'carica_coordinamento'::boolean and not exists (
    select 1 from picus_demo.fixture where nome = 'coordinamento-offerta-orari-v1'
) as recupera_offerta \gset

\if :recupera_offerta
-- M01 della V2 è la misura con ID 1, anche se il Banco ne ha cambiato il codice.
do $$
begin
    if exists (
        select 1 from utenze_account a
        join utenze_profili_opt p on p.account_id = a.id
        join catalogo_offerte_opt o on o.opt_id = a.id
        where a.email = 'opt-b@picus.test' and a.ruolo = 'OPT'
          and (p.codice_struttura <> 'OPT-02'
               or exists (select 1 from catalogo_misure m where m.codice = 'M01' and m.id <> 1)
               or not exists (select 1 from catalogo_offerte_opt m01 where m01.opt_id = a.id and m01.misura_id = 1))
    ) then
        raise exception 'Origine dell’offerta di OPT B non verificabile: controlla la coppia originale con M01';
    end if;
end $$;

insert into picus_demo.offerte_fixture (fixture, opt_id, misura_id, codice_seme)
select 'coordinamento-v1', o.opt_id, o.misura_id, 'M01'
from utenze_account a
join utenze_profili_opt p on p.account_id = a.id and p.codice_struttura = 'OPT-02'
join catalogo_offerte_opt o on o.opt_id = a.id and o.misura_id = 1
where a.email = 'opt-b@picus.test' and a.ruolo = 'OPT';
\endif

create temporary table demo_offerta_coordinamento on commit drop as
select o.opt_id, o.misura_id
from picus_demo.offerte_fixture f
join catalogo_offerte_opt o using (opt_id, misura_id)
join utenze_account a on a.id = o.opt_id and a.email = 'opt-b@picus.test' and a.ruolo = 'OPT' and a.stato = 'ATTIVO'
join catalogo_misure m on m.id = o.misura_id and m.attiva
where f.fixture = 'coordinamento-v1' and o.attiva
for update of o;

with inserite as (
    insert into catalogo_orari_settimanali (opt_id, misura_id, giorno, inizio, fine)
    select o.opt_id, o.misura_id, f.giorno, f.inizio, f.fine
    from demo_offerta_coordinamento o
    cross join (values (2, time '09:00', time '12:00'), (4, time '14:00', time '17:00')) f(giorno, inizio, fine)
    where not exists (
        select 1 from catalogo_orari_settimanali s where s.opt_id = o.opt_id and s.misura_id = o.misura_id
    )
    returning opt_id, misura_id
)
update catalogo_offerte_opt o set versione_orari = o.versione_orari + 1
where (o.opt_id, o.misura_id) in (select f.opt_id, f.misura_id from inserite f);

insert into picus_demo.fixture (nome) values ('coordinamento-offerta-orari-v1')
on conflict do nothing;
commit;
