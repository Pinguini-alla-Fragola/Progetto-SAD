-- Scenario facoltativo per il database della demo. Eseguire con psql e ON_ERROR_STOP.
begin;
set local time zone 'Europe/Rome';
select pg_advisory_xact_lock(250, 230000);

select not exists (
    select 1 from picus_demo.fixture where nome = 'simulazione-campania-v1'
) as carica_simulazione \gset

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
select numero, numero <= 3 as account_di_prova, codice as comune, 'OPT-MAPPA-' || lpad(numero::text, 3, '0') as codice,
       'OPT sintetica ' || lpad(numero::text, 3, '0') || ' – ' || nome as nome,
       '99125000' || lpad(numero::text, 3, '0') as codice_fiscale,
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
           or p.codice_fiscale is distinct from f.codice_fiscale
           or a.nome is distinct from (split_part(f.nome, ' – ', 1) || ' – ' || c.nome)
    ) then
        raise exception 'Un’identità riservata alla fixture OPT corrisponde a un profilo diverso';
    end if;
end $$;

insert into utenze_account (id, email, password_hash, nome, ruolo, stato)
select gen_random_uuid(), f.email, case when f.account_di_prova then base.password_hash end,
       f.nome, 'OPT', 'ATTIVO'
from demo_opt f cross join utenze_account base where base.email = 'opt-a@picus.test'
on conflict ((lower(email))) do update set nome = excluded.nome,
    password_hash = coalesce(utenze_account.password_hash, excluded.password_hash),
    stato = case when utenze_account.stato = 'IN_ATTESA_DI_ATTIVAZIONE' then 'ATTIVO' else utenze_account.stato end;

insert into picus_demo.account_di_prova (account_id)
select a.id from demo_opt f join utenze_account a on a.email = f.email
where f.account_di_prova
on conflict do nothing;

insert into utenze_profili_opt (account_id, codice_struttura, comune_codice, codice_fiscale)
select a.id, f.codice, f.comune, f.codice_fiscale from demo_opt f join utenze_account a on a.email = f.email
on conflict (account_id) do update set comune_codice = excluded.comune_codice;

insert into catalogo_offerte_opt (opt_id, misura_id, tramite_professionista, attiva)
select a.id, m.id, (f.numero + m.id) % 4 = 0, true
from demo_opt f join utenze_account a on a.email = f.email and a.stato = 'ATTIVO'
join catalogo_misure m on m.attiva and m.codice in (
    'M01', 'M' || lpad(((f.numero - 1) % 11 + 2)::text, 2, '0'),
    case when f.numero % 4 = 0 then 'M' || lpad(((f.numero + 4) % 11 + 2)::text, 2, '0') end
)
on conflict (opt_id, misura_id) do nothing;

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

insert into utenze_profili_operatore (account_id, tipologia, comune_codice, centro_picus)
select id, case when numero % 3 = 0 then 'ESTERNO_PAGATO_BANCO' else 'INTERNO_BANCO' end,
       comune, false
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

-- Quattro trimestri chiusi. I pesi distribuiscono 230.000 persone dichiarate su M01 nel periodo.
create temporary table demo_trimestri on commit drop as
select extract(year from t.inizio)::integer as anno, extract(quarter from t.inizio)::integer as trimestre,
       t.inizio + interval '3 months' as chiusura, q.totale
from (values (1, 60400), (2, 58100), (3, 54800), (4, 56700)) q(indietro, totale)
cross join lateral (
    select date_trunc('quarter', current_timestamp) - make_interval(months => q.indietro * 3) as inizio
) t;

with pesi as (
    select u.*, sum(peso) over (order by numero) as cumulato, sum(peso) over () as totale_pesi
    from demo_utenti u where u.ruolo = 'OPT' and u.numero <= 450
), base as (
    select p.*, t.anno, t.trimestre, t.chiusura,
           t.totale * p.cumulato / p.totale_pesi - t.totale * (p.cumulato - p.peso) / p.totale_pesi as persone
    from pesi p cross join demo_trimestri t
)
insert into monitoraggio_conteggi_opt (id, opt_id, anno, trimestre, misura_id, voce, valore, aggiornato_il)
select gen_random_uuid(), b.id, b.anno, b.trimestre, o.misura_id, v.voce, v.valore,
       least(b.chiusura + make_interval(days => b.numero % 14, hours => 9), current_timestamp)
from base b
join catalogo_offerte_opt o on o.opt_id = b.id and o.attiva
join catalogo_misure m on m.id = o.misura_id and m.attiva
cross join lateral (
    select case when m.codice = 'M01' then b.persone else b.persone / (3 + b.numero % 5) end as persone
) k
cross join lateral (values
    ('PERSONE_RAGGIUNTE', k.persone),
    ('MINORI', k.persone / 5),
    ('ANZIANI', case when b.numero % 19 = 0 then 0 else k.persone / 6 end),
    ('NUCLEI_FAMILIARI', k.persone / 4)
) v(voce, valore)
join monitoraggio_categorie c on c.codice = v.voce and c.attiva
where v.voce <> 'MINORI' or b.numero % 11 <> 0
on conflict (opt_id, anno, trimestre, misura_id, voce) do nothing;

-- Usa la configurazione TM-OP-01 del periodo; il profilo transitorio ammette il tracciato 0.1.
with nuove_schede as (
    insert into monitoraggio_schede_operatore (
        id, operatore_id, anno, trimestre, inviata_il, versione_tracciato, versione_categorie_id,
        nome, cognome, qualifica, tipologia_contratto, area_livello, ore, scala_ore,
        costo_orario_lordo, scala_costo_orario_lordo
    )
    select gen_random_uuid(), u.id, t.anno, t.trimestre,
           least(t.chiusura + make_interval(days => u.numero % 12, hours => 11), current_timestamp),
           '0.1', conf.versione_id, 'Operatore', 'Demo ' || u.numero::text,
           (array['Assistente sociale', 'Educatore', 'Operatore di sportello'])[1 + u.numero % 3],
           case when u.numero % 3 = 2 and not u.centro_picus then 'Esterno' else 'Interno' end,
           'Area servizi', 56 + (u.numero * t.trimestre % 423) / 2.0, 1, 19 + (u.numero % 7) * 1.25, 2
    from demo_utenti u cross join demo_trimestri t
    left join monitoraggio_configurazioni_trimestre conf
        on conf.tracciato = 'TM-OP-01' and conf.anno = t.anno and conf.trimestre = t.trimestre
    where u.ruolo = 'OPERATORE' and (u.centro_picus or (u.numero + t.trimestre) % 13 <> 0)
      and (conf.versione_id is not null or not exists (
          select 1 from monitoraggio_versioni_categorie where tracciato = 'TM-OP-01' and stato = 'PUBBLICATA'
      ))
    on conflict (operatore_id, anno, trimestre) do nothing
    returning id, ore, versione_categorie_id
)
insert into monitoraggio_conteggi_scheda (scheda_id, categoria, valore)
select s.id, v.codice, floor(s.ore / (2 + v.ordine))::bigint
from nuove_schede s
cross join lateral (
    select codice, ordine from monitoraggio_voci_versione_categorie where versione_id = s.versione_categorie_id
    union all
    select x.codice, x.ordine from (values ('PERSONE_RAGGIUNTE', 0), ('MINORI', 1), ('ANZIANI', 2)) x(codice, ordine)
    where (s.versione_categorie_id is null or exists (
        select 1 from monitoraggio_versioni_categorie where id = s.versione_categorie_id and stato = 'LEGACY'
    ))
    and not exists (select 1 from monitoraggio_voci_versione_categorie where versione_id = s.versione_categorie_id)
) v;

insert into picus_demo.fixture (nome) values ('simulazione-campania-v1');
\else
\echo Simulazione Campania gia caricata in questo volume.
\endif
commit;
