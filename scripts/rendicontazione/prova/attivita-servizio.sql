-- Attività registrata dal servizio della rendicontazione dopo la copia, per la prova di riporta-dati.sh: una
-- scheda nuova, due rettifiche (una cambia le figure dichiarate), una figura professionale nuova, una finestra di
-- rettifica cambiata ed eventi dell'outbox sul terzo trimestre 2026.

-- Scheda nuova del quarto trimestre.
insert into schede (id, autore_id, tipo, anno, trimestre, inviata_il, numero_versione, rettificata_il,
        nome, cognome, codice_fiscale, luogo_nascita, data_nascita, tipologia_contratto, livello, costo_orario, ore,
        nuclei_incontrati, nuclei_servizi_pubblici, nuclei_servizi_privati, donne, uomini, eta_minori, eta_18_29,
        eta_30_64, eta_da_65, disabilita, paesi_terzi, stranieri_minoranze, senza_dimora) values
    ('20000000-0000-4000-8000-000000000007', '10000000-0000-4000-8000-000000000003', 'OPERATORE', 2026, 4,
        '2026-12-10 16:20:00+01', 1, null,
        'Nicolò', 'D''Angelo', 'DNGNCL90A01I208K', 'Sant''Anastasia', '1990-01-01',
        'CO_CO_CO', 'D3', 31.00, 52.00,
        7, 3, 1, 5, 4, 1, 2, 5, 1, 1, 2, 1, 0);

-- Il Banco aggiunge una figura nel servizio: l'elenco passa alla terza revisione.
insert into figure (id, nome, posizione, attiva) values
    ('50000000-0000-4000-8000-000000000002', 'Pedagogista', 5, true);
update elenco_figure set versione_record = versione_record + 1;

insert into schede_figure (scheda_id, figura_id, ore) values
    ('20000000-0000-4000-8000-000000000007', '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0002', 52.00);

-- Rettifica della scheda di Nicolò nel terzo trimestre: stesse ore, divise fra lo psicologo e la figura nuova.
update schede
   set numero_versione = 2, rettificata_il = '2026-11-20 15:00:00+01'
 where id = '20000000-0000-4000-8000-000000000003';
delete from schede_figure where scheda_id = '20000000-0000-4000-8000-000000000003';
insert into schede_figure (scheda_id, figura_id, ore) values
    ('20000000-0000-4000-8000-000000000003', '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0002', 40.25),
    ('20000000-0000-4000-8000-000000000003', '50000000-0000-4000-8000-000000000002', 8.00);

-- Rettifica della scheda di OPT La Vela: la versione del servizio è più recente di quella di PICUS.
update schede
   set numero_versione = 2, rettificata_il = '2026-11-12 11:30:00+01',
       nuclei_incontrati = 9, nuclei_servizi_pubblici = 4
 where id = '20000000-0000-4000-8000-000000000006';

-- Finestra delle OPT aperta dal servizio.
update finestre_rettifica
   set correzioni_abilitate = true, scadenza_correzioni = '2027-01-15 23:59:59+01',
       versione_record = versione_record + 1
 where tipo = 'OPT';

-- Eventi dell'outbox. Il primo è già stato consegnato e va ignorato: PICUS non ha avvisi del secondo trimestre.
-- Sul terzo trimestre PICUS ha già il passaggio 1: i due eventi con progressivo 1 (uno vecchio, rimasto non
-- inviato, e uno ripetuto) non creano avvisi; la riapertura con progressivo 2 crea un avviso per ogni account
-- attivo del Banco.
insert into outbox (id, tipo, chiave, dati, traceparent, creato_il, inviato_il, tentativi) values
    ('40000000-0000-4000-8000-000000000001', 'TrimestreCompletato', '2026-2',
        '{"anno": 2026, "trimestre": 2, "attesi": 3, "ricevuti": 3, "progressivo": 1}', null,
        '2026-07-15 08:00:00+02', '2026-07-15 08:00:05+02', 1),
    ('40000000-0000-4000-8000-000000000002', 'TrimestreCompletato', '2026-3',
        '{"anno": 2026, "trimestre": 3, "attesi": 4, "ricevuti": 4, "progressivo": 1}',
        '00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01', '2026-10-05 06:59:58+02', null, 3),
    ('40000000-0000-4000-8000-000000000003', 'TrimestreCompletato', '2026-3',
        '{"anno": 2026, "trimestre": 3, "attesi": 4, "ricevuti": 4, "progressivo": 1}', null,
        '2026-10-05 06:59:59+02', null, 0),
    ('40000000-0000-4000-8000-000000000004', 'TrimestreRiaperto', '2026-3',
        '{"anno": 2026, "trimestre": 3, "attesi": 5, "ricevuti": 4, "progressivo": 2}', null,
        '2026-11-02 10:00:00+01', null, 0);
