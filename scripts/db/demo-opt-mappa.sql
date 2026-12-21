-- Scenario facoltativo per il database della demo. Eseguire con psql e ON_ERROR_STOP.
begin;
set local time zone 'Europe/Rome';
select pg_advisory_xact_lock(250, 230000);

do $$
begin
    if not exists (select 1 from picus_demo.credenziali) then
        raise exception 'Avvia prima PICUS con il profilo demo';
    end if;
end $$;

select not exists (
    select 1 from picus_demo.fixture where nome = 'simulazione-campania-v1'
) as carica_simulazione \gset

-- Le stesse coppie OPT-misura servono per dichiarare le offerte e aggiornare i volumi esistenti.
create temporary table demo_misure_opt on commit drop as
select n.numero, m.ordine, m.indice, 'M' || lpad(m.indice::text, 2, '0') as codice
from generate_series(1, 450) n(numero)
cross join lateral (values
    (1, 1),
    (2, (n.numero - 1) % 11 + 2),
    (3, case when n.numero % 4 = 0 then (n.numero + 4) % 11 + 2 end)
) m(ordine, indice)
where m.indice is not null;

\if :carica_simulazione
do $$
begin
    if (select count(*) from utenze_account where stato = 'ATTIVO' and
        ((email = 'banco@picus.test' and ruolo = 'BANCO') or
         (email in ('opt-a@picus.test', 'opt-b@picus.test') and ruolo = 'OPT') or
         (email = 'operatore@picus.test' and ruolo = 'OPERATORE'))) <> 4 then
        raise exception 'Avvia prima PICUS con gli account demo attivi';
    end if;
end $$;

-- Garantisce almeno una sede per comune, con più OPT nei capoluoghi e nell'area napoletana.
create temporary table demo_opt on commit drop as
with quote (sigla, comuni, opt) as (
    values ('AV', 32, 62), ('BN', 22, 42), ('CE', 36, 83), ('NA', 58, 162), ('SA', 52, 101)
), territori as (
    select q.*, c.codice, c.nome, c.codice_istat,
           row_number() over (
               partition by q.sigla
               order by (c.nome in ('Avellino', 'Benevento', 'Caserta', 'Napoli', 'Salerno')) desc,
                        md5('picus-demo:' || c.codice_istat), c.codice_istat
           ) as rango
    from quote q join catalogo_comuni c on c.sigla_provincia = q.sigla
    where c.codice_istat is not null
), sedi as (
    select t.*, slot, row_number() over (
        partition by sigla order by (slot <> 1), case when rango = 1 then 0 else slot end, rango, slot
    ) as posizione
    from territori t cross join lateral generate_series(1, case when rango = 1 then 12 else 4 end) slot
    where rango <= comuni
), numerate as (
    select sedi.*, row_number() over (order by sigla, codice_istat, slot)::integer as numero
    from sedi where posizione <= opt
)
select numero, codice as comune, 'OPT-MAPPA-' || lpad(numero::text, 3, '0') as codice,
       'OPT sintetica ' || lpad(numero::text, 3, '0') || ' – ' || nome as nome,
       'opt-mappa-' || lpad(numero::text, 3, '0') || '@example.invalid' as email,
       130 + (numero * 137 % 640) + case when rango = 1 then 500 else 0 end as peso
from numerate;

do $$
begin
    if (select count(*) from demo_opt) <> 450 or (select count(distinct comune) from demo_opt) <> 200 then
        raise exception 'La simulazione richiede il catalogo completo dei comuni campani';
    end if;

    -- Autorizza l'aggiornamento dei soli profili riconoscibili della fixture precedente.
    if exists (
        select 1 from demo_opt f
        join utenze_account a on a.email = f.email
        left join utenze_profili_opt p on p.account_id = a.id
        left join catalogo_comuni c on c.codice = p.comune_codice
        where a.ruolo <> 'OPT' or p.codice_struttura is distinct from f.codice
           or a.nome is distinct from (split_part(f.nome, ' – ', 1) || ' – ' || c.nome)
    ) then
        raise exception 'Un’identità riservata alla fixture OPT corrisponde a un profilo diverso';
    end if;
end $$;

insert into utenze_account (id, email, nome, ruolo, stato)
select gen_random_uuid(), f.email, f.nome, 'OPT', 'ATTIVO'
from demo_opt f
on conflict ((lower(email))) do update set nome = excluded.nome,
    stato = case when utenze_account.stato = 'IN_ATTESA_DI_ATTIVAZIONE' then 'ATTIVO' else utenze_account.stato end;

insert into utenze_profili_opt (account_id, codice_struttura, comune_codice)
select a.id, f.codice, f.comune from demo_opt f join utenze_account a on a.email = f.email
on conflict (account_id) do update set comune_codice = excluded.comune_codice;

create temporary table demo_nuove_offerte on commit drop as
select a.id as opt_id, m.id as misura_id, d.codice, (f.numero + m.id) % 4 = 0 as tramite_professionista
from demo_opt f join utenze_account a on a.email = f.email and a.stato = 'ATTIVO'
join demo_misure_opt d on d.numero = f.numero
join catalogo_misure m on m.attiva and m.codice = d.codice;

with inserite as (
    insert into catalogo_offerte_opt (opt_id, misura_id, tramite_professionista, attiva)
    select opt_id, misura_id, tramite_professionista, true from demo_nuove_offerte
    on conflict (opt_id, misura_id) do nothing
    returning opt_id, misura_id
)
insert into picus_demo.offerte_fixture (fixture, opt_id, misura_id, codice_seme)
select 'simulazione-campania-v1', i.opt_id, i.misura_id, d.codice
from inserite i join demo_nuove_offerte d using (opt_id, misura_id);

do $$
begin
    if (select count(*) from demo_nuove_offerte) <> (
        select count(*) from picus_demo.offerte_fixture where fixture = 'simulazione-campania-v1'
    ) then
        raise exception 'Offerte Campania già presenti senza un’origine verificabile';
    end if;
end $$;

create temporary table demo_operatori on commit drop as
with sedi as (
    select distinct comune from demo_opt order by comune
), numerate as (
    select comune, row_number() over (order by md5('picus-demo-operatore:' || comune), comune)::integer as numero
    from sedi
)
select numero, numero <= 3 as account_di_prova, comune, gen_random_uuid() as id,
       'operatore-demo-' || lpad(numero::text, 2, '0') || '@example.invalid' as email
from numerate where numero <= 60;

insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
select o.id, o.email, case when o.account_di_prova then base.password_hash end,
       'Operatore di prova ' || lpad(o.numero::text, 2, '0'), 'OPERATORE', 'ATTIVO'
from demo_operatori o cross join utenze_account base where base.email = 'operatore@picus.test';

insert into picus_demo.account_di_prova (account_id)
select id from demo_operatori
where account_di_prova
on conflict do nothing;

-- Codice fiscale sintetico e unico, con il carattere di controllo giusto: senza codice l'operatore non invia la
-- scheda trimestrale. Le prime dodici lettere valgono 99 nel calcolo del controllo; le cifre in posizione dispari
-- pesano secondo la tabella del codice fiscale, quella in posizione pari per il proprio valore.
insert into utenze_profili_operatore (account_id, tipologia, comune_codice, centro_picus, codice_fiscale, nome, cognome)
select id, case when numero % 3 = 0 then 'ESTERNO_PAGATO_BANCO' else 'INTERNO_BANCO' end,
       comune, false, 'DMOPRV80A01F' || lpad(numero::text, 3, '0') || chr(65 + (99
           + (array[1, 0, 5, 7, 9, 13, 15, 17, 19, 21])[numero / 100 + 1] + numero / 10 % 10
           + (array[1, 0, 5, 7, 9, 13, 15, 17, 19, 21])[numero % 10 + 1]) % 26),
       'Operatore', 'di prova ' || lpad(numero::text, 2, '0')
from demo_operatori;

insert into utenze_operatori_misure (account_id, misura_id)
select o.id, m.id from demo_operatori o join catalogo_misure m on m.attiva and m.codice in (
    'M01', 'M' || lpad((o.numero % 11 + 2)::text, 2, '0'),
    'M' || lpad(((o.numero + 5) % 11 + 2)::text, 2, '0')
);

-- I due account OPT e l'operatore della demo base partecipano allo storico consultabile.
create temporary table demo_utenti on commit drop as
select a.id, a.ruolo, coalesce(p.comune_codice, o.comune_codice) as comune,
       coalesce(f.numero, d.numero + 500, case a.email
           when 'opt-a@picus.test' then 451 when 'opt-b@picus.test' then 452 else 561 end) as numero,
       coalesce(f.peso, 510) as peso, coalesce(o.centro_picus, false) as centro_picus
from utenze_account a left join demo_opt f on f.email = a.email
left join demo_operatori d on d.id = a.id
left join utenze_profili_opt p on p.account_id = a.id
left join utenze_profili_operatore o on o.account_id = a.id
where a.stato = 'ATTIVO'
  and (f.numero is not null or d.numero is not null or a.email in ('opt-a@picus.test', 'opt-b@picus.test', 'operatore@picus.test'));

-- Un anno di richieste, con pratiche recenti ancora lavorabili e volume diverso per sede.
create temporary table demo_richieste on commit drop as
with invii as (
    select gen_random_uuid() as id, u.id as titolare_id, u.numero, n, u.comune,
           case when n % 3 = 1 then 'M01' else 'M' || lpad((1 + (u.numero * 3 + n * 7) % 12)::text, 2, '0') end as codice_misura,
           case when n <= 3 then 1 + (u.numero + n * 3) % 14 else 15 + (u.numero * 17 + n * 31) % 350 end as giorni,
           (u.numero * 29 + n * 17) % 100 as esito
    from demo_utenti u
    cross join lateral generate_series(1, 6 + u.peso / 58) n
    where u.ruolo = 'OPT'
)
select i.*, coalesce(m.id, base.id) as misura_id, coalesce(m.nome, base.nome) as nome_misura,
       current_date - giorni + make_interval(hours => 8 + (numero + n) % 10, mins => (numero * n) % 60) as inviata_il,
       case when n = 1 or (giorni <= 7 and esito < 18) then 'CREATA'
            when n = 2 or (giorni <= 14 and esito < 47) then 'PRESA_IN_CARICO'
            when esito < 9 then 'ANNULLATA'
            when esito < 23 then 'RIFIUTATA'
            when giorni <= 14 or esito < 31 then 'IN_PROGRAMMAZIONE'
            else 'CONFERMATA' end as stato
from invii i
join catalogo_misure base on base.codice = 'M01' and base.attiva
left join catalogo_misure m on m.codice = i.codice_misura and m.attiva;

-- Calcola una volta le opzioni valide per misura e territorio, anche per gli interpelli storici.
create temporary table demo_opzioni on commit drop as
with coppie as (
    select distinct comune, misura_id from demo_richieste
), erogatori as (
    select u.*, o.misura_id from demo_utenti u join catalogo_offerte_opt o on o.opt_id = u.id and o.attiva
    union all
    select u.*, m.misura_id from demo_utenti u join utenze_operatori_misure m on m.account_id = u.id
), vicini as (
    select comune_a as comune, comune_b as vicino from catalogo_adiacenze
    union all
    select comune_b, comune_a from catalogo_adiacenze
)
select c.comune, c.misura_id, e.id as erogatore_id,
       case when c.comune = e.comune then 'STESSO_COMUNE' else 'COMUNE_LIMITROFO' end as ambito
from coppie c join erogatori e using (misura_id)
where c.comune = e.comune or exists (
    select 1 from vicini v where v.comune = c.comune and v.vicino = e.comune
)
union all
select c.comune, c.misura_id, e.id, 'CENTRO_PICUS_A_DISTANZA'
from coppie c join erogatori e using (misura_id)
join catalogo_misure m on m.id = c.misura_id and m.erogabile_a_distanza
where e.centro_picus;
create index on demo_opzioni (comune, misura_id);

create temporary table demo_pratiche on commit drop as
select r.*, scelta.erogatore_id, scelta.ambito,
       case when scelta.erogatore_id is null and r.stato in ('CONFERMATA', 'IN_PROGRAMMAZIONE')
            then 'RIFIUTATA' else r.stato end as stato_finale,
       scelta.erogatore_id is not null and (r.stato in ('CONFERMATA', 'RIFIUTATA', 'IN_PROGRAMMAZIONE')
                                         or (r.stato = 'ANNULLATA' and r.numero % 2 = 0)) as assegnata,
       scelta.erogatore_id is not null and (r.stato = 'CONFERMATA'
                                         or (r.stato = 'ANNULLATA' and r.numero % 4 = 0)) as con_accordo
from demo_richieste r
left join lateral (
    select o.erogatore_id, o.ambito from demo_opzioni o
    where o.comune = r.comune and o.misura_id = r.misura_id
      and r.stato <> 'CREATA' and (r.stato <> 'PRESA_IN_CARICO' or r.esito % 4 <> 0)
    order by case when o.ambito = 'CENTRO_PICUS_A_DISTANZA' and r.esito % 9 = 0 then 0
                  when o.erogatore_id = r.titolare_id then 4
                  when o.ambito = 'COMUNE_LIMITROFO' and r.esito % 4 = 0 then 1
                  when o.ambito = 'STESSO_COMUNE' then 2
                  when o.ambito = 'COMUNE_LIMITROFO' then 3 else 5 end,
             md5(r.id::text || o.erogatore_id::text), o.erogatore_id
    limit 1
) scelta on true;

insert into richieste (
    id, titolare_id, misura_id, comune_codice, tipo_destinatario, description, inviata_il, stato, riferimento_invio,
    erogatore_id, erogatore_ambito, accordo_modalita, accordo_data_ora, accordo_luogo, accordo_link,
    accordo_nome_referente, accordo_cognome_referente, accordo_telefono_referente, motivo_annullamento
)
select p.id, p.titolare_id, p.misura_id, p.comune, case when p.n % 4 = 0 then 'NUCLEO' else 'PERSONA' end,
       case when p.n % 7 <> 0 then '[Demo] ' || (array[
           'Primo orientamento al servizio e verifica degli orari disponibili.',
           'Serve un appuntamento in una fascia compatibile con il trasporto locale.',
           'Si richiede disponibilità per un primo colloquio nelle prossime settimane.',
           'Preferibile un contatto in mattinata.'])[1 + p.esito % 4] end,
       p.inviata_il, p.stato_finale, gen_random_uuid(),
       case when p.assegnata then p.erogatore_id end, case when p.assegnata then p.ambito end,
       case when p.con_accordo then case when p.ambito = 'CENTRO_PICUS_A_DISTANZA' then 'A_DISTANZA' else 'IN_PRESENZA' end end,
       case when p.con_accordo then p.inviata_il + make_interval(days => 4 + p.esito % 18, hours => 1) end,
       case when p.con_accordo and p.ambito <> 'CENTRO_PICUS_A_DISTANZA' then 'Sportello demo – ' || c.nome end,
       case when p.con_accordo and p.ambito = 'CENTRO_PICUS_A_DISTANZA'
            then 'https://appuntamenti.example.invalid/' || p.id::text end,
       case when p.con_accordo and p.ambito <> 'CENTRO_PICUS_A_DISTANZA' then 'Referente' end,
       case when p.con_accordo and p.ambito <> 'CENTRO_PICUS_A_DISTANZA' then 'Dimostrativo' end,
       case when p.con_accordo and p.ambito <> 'CENTRO_PICUS_A_DISTANZA' then '0000000000' end,
       case when p.stato = 'ANNULLATA' then (array['Cambiata disponibilità.',
           'Il supporto non è più necessario.', 'La OPT ha chiesto di ripianificare.'])[1 + p.esito % 3] end
from demo_pratiche p join catalogo_comuni c on c.codice = p.comune;

-- Dello storico dei cambi di stato la demo registra solo l'invio, come V36 per le pratiche già presenti.
insert into richieste_transizioni (id, richiesta_id, stato_da, stato_a, attore_id, ruolo_attore, avvenuta_il)
select gen_random_uuid(), p.id, null, 'CREATA', p.titolare_id, 'OPT', p.inviata_il
from demo_pratiche p;

-- Interpelli locali con diniego prima di ricorrere al Centro PICUS o di cambiare erogatore.
with precedenti as (
    select p.id as richiesta_id, o.erogatore_id, o.ambito, p.nome_misura, p.inviata_il,
           row_number() over (partition by p.id order by o.ambito, o.erogatore_id) as posizione,
           coalesce(p.ambito = 'CENTRO_PICUS_A_DISTANZA', false) as tutti
    from demo_pratiche p join demo_opzioni o using (comune, misura_id)
    where o.ambito <> 'CENTRO_PICUS_A_DISTANZA' and o.erogatore_id <> p.erogatore_id
      and (p.ambito = 'CENTRO_PICUS_A_DISTANZA' or p.esito % 4 = 0)
)
insert into richieste_contatti_disponibilita (id, richiesta_id, erogatore_id, ambito, nome_misura, inviato_il, esito)
select gen_random_uuid(), richiesta_id, erogatore_id, ambito, nome_misura,
       inviata_il + interval '1 hour' + posizione * interval '1 minute', 'NON_DISPONIBILE'
from precedenti where tutti or posizione = 1
order by richiesta_id, posizione;

insert into richieste_contatti_disponibilita (id, richiesta_id, erogatore_id, ambito, nome_misura, inviato_il, esito)
select gen_random_uuid(), id, erogatore_id, ambito, nome_misura, inviata_il + interval '5 hours',
       case when assegnata then 'DISPONIBILE'
            when stato = 'PRESA_IN_CARICO' and esito % 4 = 1 then 'IN_ATTESA'
            when stato = 'PRESA_IN_CARICO' and esito % 4 = 2 then 'DISPONIBILE'
            else 'NON_DISPONIBILE' end
from demo_pratiche where erogatore_id is not null;

insert into comunicazioni_avvisi_operativi (id, richiesta_id, contatto_id, destinatario_id, tipo, registrato_il)
select gen_random_uuid(), c.richiesta_id, c.id, c.erogatore_id, 'RICHIESTA_DISPONIBILITA', c.inviato_il
from richieste_contatti_disponibilita c join demo_pratiche p on p.id = c.richiesta_id;

insert into comunicazioni_avvisi_operativi (id, richiesta_id, destinatario_id, tipo, registrato_il)
select gen_random_uuid(), p.id, d.id, 'RICHIESTA_ANNULLATA', p.inviata_il + interval '8 hours'
from demo_pratiche p cross join lateral (
    select id from utenze_account where email = 'banco@picus.test'
    union select p.titolare_id
    union select p.erogatore_id where p.assegnata
) d
where p.stato = 'ANNULLATA';

-- Messaggi del Banco con platee diverse, allegati e ricevute parziali o complete.
create temporary table demo_comunicazioni on commit drop as
select gen_random_uuid() as id, n,
       (array['TUTTE_LE_OPT', 'GRUPPO_OPT', 'TUTTI_GLI_OPERATORI', 'GRUPPO_OPERATORI'])[1 + (n - 1) % 4] as tipo,
       (array['Orari degli sportelli', 'Scadenze di rendicontazione', 'Aggiornamento dei recapiti',
              'Incontro di coordinamento', 'Disponibilità estiva', 'Verifica delle misure in catalogo'])[1 + (n - 1) % 6] as titolo,
       current_date - (1 + (n - 1) * 7) + interval '10 hours' as inviata_il
from generate_series(1, 48) n;

insert into comunicazioni (id, mittente_id, titolo, testo, tipo_destinatari, genere, inviata_il)
select d.id, a.id, '[Demo] ' || d.titolo,
       (array['Verificate i nuovi orari prima di fissare gli appuntamenti con le sedi.',
              'Controllate i dati del trimestre e segnalate eventuali correzioni al Banco.',
              'Vi chiediamo di verificare la disponibilità per le prossime settimane.',
              'Confermate la ricezione e tenete a disposizione questa nota per il prossimo incontro.'])[1 + d.n % 4],
       d.tipo, 'COMUNICAZIONE', d.inviata_il
from demo_comunicazioni d cross join utenze_account a where a.email = 'banco@picus.test';

insert into comunicazioni_destinatari (comunicazione_id, destinatario_id, confermata_il)
select d.id, u.id, case when (u.numero + d.n) % 9 < case when d.n < 5 then 4 else 7 end
                        then least(d.inviata_il + make_interval(hours => 2 + u.numero % 36), current_timestamp) end
from demo_comunicazioni d join demo_utenti u on
    (u.ruolo = 'OPT' and (d.tipo = 'TUTTE_LE_OPT' or (d.tipo = 'GRUPPO_OPT' and (u.numero + d.n) % 5 = 0)))
    or (u.ruolo = 'OPERATORE' and (d.tipo = 'TUTTI_GLI_OPERATORI' or
                                 (d.tipo = 'GRUPPO_OPERATORI' and (u.numero + d.n) % 3 = 0)));

insert into comunicazioni_allegati (id, comunicazione_id, nome_file, tipo_mime, dimensione_byte, contenuto)
select gen_random_uuid(), d.id, 'promemoria-demo.txt', 'text/plain', octet_length(t.contenuto), t.contenuto
from demo_comunicazioni d cross join lateral (
    select convert_to(d.titolo || E'\nOrari e riferimenti di esempio per la simulazione PICUS.', 'UTF8') as contenuto
) t where d.n % 4 = 0;

-- Quattro trimestri chiusi. I pesi distribuiscono tra le OPT circa 230.000 destinatari finali nel periodo.
create temporary table demo_trimestri on commit drop as
select extract(year from t.inizio)::integer as anno, extract(quarter from t.inizio)::integer as trimestre,
       t.inizio + interval '3 months' as chiusura, q.totale
from (values (1, 60400), (2, 58100), (3, 54800), (4, 56700)) q(indietro, totale)
cross join lateral (
    select date_trunc('quarter', current_timestamp) - make_interval(months => q.indietro * 3) as inizio
) t;

-- Conteggi delle OPT: i destinatari finali di ogni OPT sono la sua quota del totale del trimestre; le altre voci ne
-- sono frazioni fisse, così fasce d'età, «di cui» e nuclei rispettano le quadrature del modello.
with pesi as (
    select u.*, sum(peso) over (order by numero) as cumulato, sum(peso) over () as totale_pesi
    from demo_utenti u where u.ruolo = 'OPT' and u.numero <= 450
), base as (
    select p.id, p.numero, t.anno, t.trimestre, t.chiusura,
           least(999999, round(t.totale * p.cumulato / p.totale_pesi
               - t.totale * (p.cumulato - p.peso) / p.totale_pesi))::integer as destinatari
    from pesi p cross join demo_trimestri t
), conteggi as (
    select b.*, b.destinatari * 52 / 100 as donne, b.destinatari / 5 as minori,
           case when b.numero % 19 = 0 then 0 else b.destinatari / 6 end as anziani,
           b.destinatari / 3 as adulti, b.destinatari / 4 as nuclei
    from base b
)
insert into monitoraggio_schede (
    id, autore_id, tipo, anno, trimestre, inviata_il,
    nuclei_incontrati, nuclei_servizi_pubblici, nuclei_servizi_privati, donne, uomini,
    eta_minori, eta_18_29, eta_30_64, eta_da_65, disabilita, paesi_terzi, stranieri_minoranze, senza_dimora
)
select gen_random_uuid(), c.id, 'OPT', c.anno, c.trimestre,
       least(c.chiusura + make_interval(days => c.numero % 14, hours => 9), current_timestamp),
       c.nuclei, c.nuclei / 3, c.nuclei / 5, c.donne, c.destinatari - c.donne,
       c.minori, c.destinatari - c.minori - c.adulti - c.anziani, c.adulti, c.anziani,
       c.destinatari / 20, c.destinatari / 8, c.destinatari / 10, c.destinatari / 25
from conteggi c
where c.numero % 23 <> 0
on conflict (autore_id, anno, trimestre) do nothing;

-- Schede degli operatori: qualcuno manca in ogni trimestre, come accade davvero.
with operatori as (
    select u.id, u.numero, u.centro_picus, a.nome as nome_account, p.codice_fiscale
    from demo_utenti u
    join utenze_account a on a.id = u.id
    join utenze_profili_operatore p on p.account_id = u.id
    where u.ruolo = 'OPERATORE' and p.codice_fiscale is not null
), schede as (
    select o.*, t.anno, t.trimestre, t.chiusura, 4 + (o.numero * t.trimestre) % 37 as destinatari,
           (array['FULL_TIME_INDETERMINATO', 'PART_TIME_INDETERMINATO', 'CO_CO_CO', 'PRESTAZIONE_OPERA'])
               [1 + o.numero % 4] as contratto
    from operatori o cross join demo_trimestri t
    where o.centro_picus or (o.numero + t.trimestre) % 13 <> 0
)
insert into monitoraggio_schede (
    id, autore_id, tipo, anno, trimestre, inviata_il, nome, cognome, codice_fiscale, luogo_nascita, data_nascita,
    tipologia_contratto, livello, costo_orario, ore,
    nuclei_incontrati, nuclei_servizi_pubblici, nuclei_servizi_privati, donne, uomini,
    eta_minori, eta_18_29, eta_30_64, eta_da_65, disabilita, paesi_terzi, stranieri_minoranze, senza_dimora
)
select gen_random_uuid(), s.id, 'OPERATORE', s.anno, s.trimestre,
       least(s.chiusura + make_interval(days => s.numero % 12, hours => 11), current_timestamp),
       split_part(s.nome_account, ' ', 1), substr(s.nome_account, length(split_part(s.nome_account, ' ', 1)) + 2),
       s.codice_fiscale, 'Napoli', date '1975-01-01' + (s.numero * 97) % 9000,
       s.contratto,
       case when s.contratto like '%INDETERMINATO' then (array['C3', 'D1', 'D2', 'D3'])[1 + s.numero % 4] end,
       19 + (s.numero % 7) * 1.25, 56 + (s.numero * s.trimestre % 423) / 2.0,
       s.destinatari / 2 + 1, s.destinatari / 5, s.destinatari / 7, s.destinatari / 2, s.destinatari - s.destinatari / 2,
       s.destinatari / 4, s.destinatari / 4, s.destinatari - s.destinatari / 4 * 2 - s.destinatari / 8,
       s.destinatari / 8, s.destinatari / 10, s.destinatari / 6, s.destinatari / 9, s.destinatari / 12
from schede s
on conflict (autore_id, anno, trimestre) do nothing;

-- Le ore di ogni scheda sono la somma delle sue figure professionali: una figura per scheda, due per un operatore
-- su quattro con le ore divise sei a quattro. Le figure sono quelle che il Banco ha in quel momento.
with figure as (
    select id, (row_number() over (order by posizione))::integer - 1 as indice from monitoraggio_figure
), voci as (
    select s.id, s.ore, u.numero % nullif(f.quante, 0) as prima,
           case when u.numero % 4 = 0 and f.quante > 1 then (u.numero + 1) % f.quante end as seconda,
           case when u.numero % 4 = 0 and f.quante > 1 then round(s.ore * 1.2) / 2 else s.ore end as ore_prima
    from monitoraggio_schede s
    join demo_utenti u on u.id = s.autore_id
    cross join (select count(*)::integer as quante from monitoraggio_figure) f
    where s.tipo = 'OPERATORE'
      and not exists (select 1 from monitoraggio_schede_figure d where d.scheda_id = s.id)
)
insert into monitoraggio_schede_figure (scheda_id, figura_id, ore)
select v.id, f.id, case when f.indice = v.prima then v.ore_prima else v.ore - v.ore_prima end
from voci v join figure f on f.indice in (v.prima, v.seconda);

insert into picus_demo.fixture (nome) values ('simulazione-campania-v1');
\else
\echo Simulazione Campania gia caricata in questo volume.
\endif

-- Integra la simulazione anche sui volumi che hanno già caricato lo storico v1.
select not exists (
    select 1 from picus_demo.fixture where nome = 'simulazione-campania-orari-v1'
) as carica_orari \gset

create temporary table demo_opt_campania on commit drop as
select a.id, n.numero, p.comune_codice
from generate_series(1, 450) n(numero)
join utenze_account a on a.email = 'opt-mappa-' || lpad(n.numero::text, 3, '0') || '@example.invalid'
join utenze_profili_opt p on p.account_id = a.id
    and p.codice_struttura = 'OPT-MAPPA-' || lpad(n.numero::text, 3, '0')
where a.ruolo = 'OPT';

select not :'carica_simulazione'::boolean and not exists (
    select 1 from picus_demo.fixture where nome = 'simulazione-campania-offerte-orari-v2'
) as recupera_offerte \gset

\if :recupera_offerte
-- V2 ha inserito M01–M12 nell'ordine degli ID 1–12. Una rinomina conserva questo identificativo.
-- Il seed precedente non registrava la provenienza: ricostruiscila solo con le coppie originali verificabili.
do $$
begin
    if (select count(*) from demo_opt_campania) <> 450
        or exists (
            select 1 from demo_misure_opt d join catalogo_misure m on m.codice = d.codice
            where m.id <> d.indice
        )
        or exists (
            select 1 from demo_opt_campania f
            join utenze_account a on a.id = f.id and a.stato = 'ATTIVO'
            join demo_misure_opt d on d.numero = f.numero
            join catalogo_misure m on m.id = d.indice and m.attiva
            where not exists (
                select 1 from catalogo_offerte_opt o where o.opt_id = f.id and o.misura_id = m.id
            )
        ) then
        raise exception 'Origine delle offerte Campania non verificabile: controlla identità, codici e coppie OPT–misura originali';
    end if;
end $$;

insert into picus_demo.offerte_fixture (fixture, opt_id, misura_id, codice_seme)
select 'simulazione-campania-v1', o.opt_id, o.misura_id, d.codice
from demo_opt_campania f join demo_misure_opt d using (numero)
join catalogo_offerte_opt o on o.opt_id = f.id and o.misura_id = d.indice;
\endif

\if :carica_orari
-- Le OPT del vecchio dataset senza credenziali ricevono la password del profilo demo.
-- Una password già impostata e lo stato dell'account restano come sono.
update utenze_account a set password_hash = c.password_hash
from demo_opt_campania f cross join picus_demo.credenziali c
where a.id = f.id and a.stato = 'ATTIVO' and a.password_hash is null;

insert into picus_demo.account_di_prova (account_id)
select id from demo_opt_campania
on conflict do nothing;

create temporary table demo_offerte_orari on commit drop as
select f.numero, o.opt_id, o.misura_id, origine.codice_seme as codice
from demo_opt_campania f
join utenze_account a on a.id = f.id and a.stato = 'ATTIVO'
join picus_demo.offerte_fixture origine on origine.opt_id = f.id and origine.fixture = 'simulazione-campania-v1'
join catalogo_offerte_opt o using (opt_id, misura_id)
join catalogo_misure m on m.id = o.misura_id and m.attiva
where o.attiva and f.comune_codice = 'napoli'
  and ((f.numero in (265, 255, 256) and origine.codice_seme = 'M01')
       or (f.numero = 265 and origine.codice_seme = 'M02'))
order by o.opt_id, o.misura_id
for update of o;

-- Un gruppo ristretto di pratiche riconoscibili, con appuntamenti nella settimana dopo il caricamento.
create temporary table demo_pratiche_orari on commit drop as
select gen_random_uuid() as id, titolare.id as titolare_id, banco.id as banco_id,
       m.id as misura_id, m.nome as nome_misura, titolare.comune_codice,
       case when f.numero is not null then o.opt_id end as erogatore_id,
       f.stato, '[Demo] ' || f.titolo as descrizione, f.proposta,
       current_timestamp - interval '1 day' as inviata_il,
       (current_date + (1 + (6 + f.giorno - extract(isodow from current_date)::integer) % 7)
           + f.ora)::timestamptz as incontro
from (values
    (265, 'M01', 'CONFERMATA', 2, time '10:00', false, 'Colloquio di accoglienza del martedì mattina'),
    (265, 'M01', 'CONFERMATA', 2, time '15:00', false, 'Secondo colloquio di accoglienza del martedì'),
    (255, 'M01', 'CONFERMATA', 5, time '10:00', false, 'Colloquio di accoglienza del venerdì'),
    (265, 'M01', 'IN_PROGRAMMAZIONE', 4, time '11:00', true, 'Proposta di accoglienza nella fascia del giovedì'),
    (265, 'M02', 'IN_PROGRAMMAZIONE', null, null, false, 'Orientamento da fissare con orari diversi'),
    (256, 'M01', 'IN_PROGRAMMAZIONE', null, null, false, 'Accoglienza da fissare con la OPT 256'),
    (null, 'M01', 'PRESA_IN_CARICO', null, null, false, 'Confronto del carico degli erogatori di Napoli')
) f(numero, codice, stato, giorno, ora, proposta, titolo)
join demo_offerte_orari o on o.numero = coalesce(f.numero, 265) and o.codice = f.codice
join catalogo_misure m on m.id = o.misura_id
cross join lateral (
    select a.id, p.comune_codice from utenze_account a
    join utenze_profili_opt p on p.account_id = a.id
    where a.email = 'opt-a@picus.test' and a.ruolo = 'OPT' and a.stato = 'ATTIVO' and p.comune_codice = 'napoli'
) titolare
cross join utenze_account banco
where banco.email = 'banco@picus.test' and banco.ruolo = 'BANCO' and banco.stato = 'ATTIVO';

-- Le join possono escludere casi se una misura, un'offerta o un account è stato modificato nella demo.
-- In quel caso il rollback lascia la fixture ripetibile, senza fasce, pratiche o marcatori parziali.
do $$
declare
    pratiche integer;
begin
    select count(*) into pratiche from demo_pratiche_orari;
    if pratiche <> 7 then
        raise exception 'Caricamento dei casi Campania incompleto: % pratiche disponibili su 7', pratiche
            using hint = 'Verifica le misure M01 e M02, le offerte delle OPT 255, 256 e 265 a Napoli e gli account demo, poi rilancia.';
    end if;
end $$;

insert into richieste (
    id, titolare_id, misura_id, comune_codice, tipo_destinatario, description, inviata_il, stato, riferimento_invio,
    erogatore_id, erogatore_ambito, accordo_modalita, accordo_data_ora, accordo_luogo,
    accordo_nome_referente, accordo_cognome_referente, accordo_telefono_referente, esito_il
)
select id, titolare_id, misura_id, comune_codice, 'PERSONA', descrizione, inviata_il, stato, gen_random_uuid(),
       erogatore_id, case when erogatore_id is not null then 'STESSO_COMUNE' end,
       case when stato = 'CONFERMATA' then 'IN_PRESENZA' end,
       case when stato = 'CONFERMATA' then incontro end,
       case when stato = 'CONFERMATA' then 'Sportello demo – Napoli' end,
       case when stato = 'CONFERMATA' then 'Referente' end,
       case when stato = 'CONFERMATA' then 'Dimostrativo' end,
       case when stato = 'CONFERMATA' then '0000000000' end,
       case when stato = 'CONFERMATA' then inviata_il + interval '4 hours' end
from demo_pratiche_orari;

insert into richieste_transizioni (id, richiesta_id, stato_da, stato_a, attore_id, ruolo_attore, avvenuta_il)
select gen_random_uuid(), p.id, t.stato_da, t.stato_a, t.attore, t.ruolo, p.inviata_il + t.attesa
from demo_pratiche_orari p
cross join lateral (values
    (null, 'CREATA', p.titolare_id, 'OPT', interval '0', true),
    ('CREATA', 'PRESA_IN_CARICO', p.banco_id, 'BANCO', interval '1 hour', true),
    ('PRESA_IN_CARICO', 'IN_PROGRAMMAZIONE', p.banco_id, 'BANCO', interval '3 hours', p.erogatore_id is not null),
    ('IN_PROGRAMMAZIONE', 'CONFERMATA', p.banco_id, 'BANCO', interval '4 hours', p.stato = 'CONFERMATA')
) t(stato_da, stato_a, attore, ruolo, attesa, presente)
where t.presente;

insert into richieste_contatti_disponibilita (id, richiesta_id, erogatore_id, ambito, nome_misura, inviato_il, esito)
select gen_random_uuid(), id, erogatore_id, 'STESSO_COMUNE', nome_misura, inviata_il + interval '2 hours', 'DISPONIBILE'
from demo_pratiche_orari where erogatore_id is not null;

insert into richieste_proposte (id, richiesta_id, numero, autore, autore_id, modalita, data_ora, luogo, proposta_il)
select gen_random_uuid(), id, 1, 'BANCO', banco_id, 'IN_PRESENZA', incontro, 'Sportello demo – Napoli',
       inviata_il + interval '4 hours'
from demo_pratiche_orari where proposta;

insert into picus_demo.fixture (nome) values ('simulazione-campania-orari-v1');
\endif

create temporary table demo_offerte_campania on commit drop as
select f.numero, d.ordine, o.opt_id, o.misura_id, origine.codice_seme as codice
from demo_opt_campania f
join utenze_account a on a.id = f.id and a.stato = 'ATTIVO'
join picus_demo.offerte_fixture origine on origine.opt_id = f.id and origine.fixture = 'simulazione-campania-v1'
join catalogo_offerte_opt o using (opt_id, misura_id)
join catalogo_misure m on m.id = o.misura_id and m.attiva
join demo_misure_opt d on d.numero = f.numero and d.codice = origine.codice_seme
where o.attiva;

-- Blocca le coppie ancora vuote con lo stesso lock del salvataggio applicativo.
create temporary table demo_offerte_vuote on commit drop as
select d.* from demo_offerte_campania d join catalogo_offerte_opt o using (opt_id, misura_id)
where o.attiva and not exists (
    select 1 from catalogo_orari_settimanali f where f.opt_id = o.opt_id and f.misura_id = o.misura_id
)
order by o.opt_id, o.misura_id
for update of o;

-- Piccoli sportelli settimanali, con giorno e fascia diversi anche tra misure della stessa OPT.
-- Il campione di Napoli mantiene gli orari dei colloqui e della proposta già presenti.
with fasce_campione(numero, codice, giorno, inizio, fine) as (
    values
        (265, 'M01', 2, time '09:00', time '12:00'),
        (265, 'M01', 2, time '14:00', time '17:00'),
        (265, 'M01', 4, time '09:00', time '12:00'),
        (265, 'M02', 3, time '15:00', time '18:00'),
        (265, 'M02', 5, time '10:00', time '12:00'),
        (255, 'M01', 2, time '14:00', time '18:00'),
        (255, 'M01', 5, time '09:30', time '12:30'),
        (256, 'M01', 4, time '10:00', time '12:30'),
        (256, 'M01', 5, time '14:00', time '17:00')
), fasce_periodiche(turno, giorno, inizio, fine) as (
    values
        (0, 1, time '09:00', time '12:30'),
        (0, 3, time '09:00', time '12:30'),
        (1, 2, time '15:00', time '18:00'),
        (1, 4, time '14:00', time '18:00'),
        (2, 1, time '09:30', time '12:30'),
        (2, 3, time '15:00', time '18:00'),
        (2, 5, time '09:00', time '12:00'),
        (3, 2, time '09:00', time '12:00'),
        (3, 2, time '14:00', time '17:00'),
        (3, 5, time '10:00', time '12:00'),
        (4, 3, time '14:00', time '18:00'),
        (4, 6, time '09:00', time '12:00')
), offerte_vuote as (
    select o.* from demo_offerte_vuote o
    where not exists (
        select 1 from catalogo_orari_settimanali s where s.opt_id = o.opt_id and s.misura_id = o.misura_id
    )
), nuove_fasce as (
    insert into catalogo_orari_settimanali (opt_id, misura_id, giorno, inizio, fine)
    select o.opt_id, o.misura_id, f.giorno, f.inizio, f.fine
    from offerte_vuote o join fasce_campione f using (numero, codice)
    union all
    select o.opt_id, o.misura_id, f.giorno, f.inizio, f.fine
    from offerte_vuote o join fasce_periodiche f on f.turno = (o.numero + o.ordine - 1) % 5
    where not exists (
        select 1 from fasce_campione c where c.numero = o.numero and c.codice = o.codice
    )
    returning opt_id, misura_id
)
update catalogo_offerte_opt o set versione_orari = o.versione_orari + 1
where (o.opt_id, o.misura_id) in (select f.opt_id, f.misura_id from nuove_fasce f);

-- Aggiorna il solo titolo d'origine della pratica sintetica, se è ancora quello del vecchio campione.
update richieste r set description = '[Demo] Accoglienza da fissare con la OPT 256'
from demo_offerte_campania o, utenze_account titolare
where o.numero = 256 and o.codice = 'M01'
  and titolare.email = 'opt-a@picus.test' and titolare.id = r.titolare_id
  and r.erogatore_id = o.opt_id and r.misura_id = o.misura_id
  and r.description = '[Demo] Accoglienza da fissare con orari da completare'
  and not exists (
      select 1 from picus_demo.fixture where nome = 'simulazione-campania-offerte-orari-v2'
  );

do $$
declare
    vuote integer;
begin
    select count(*) into vuote from demo_offerte_campania o
    where not exists (
        select 1 from catalogo_orari_settimanali f where f.opt_id = o.opt_id and f.misura_id = o.misura_id
    );
    if vuote <> 0 then
        raise exception 'Offerte Campania attive del seed ancora senza fasce: %', vuote;
    end if;
end $$;

insert into picus_demo.fixture (nome) values ('simulazione-campania-offerte-orari-v2')
on conflict do nothing;
commit;
