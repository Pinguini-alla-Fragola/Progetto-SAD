-- Dati di prova del monitoraggio in PICUS per prova-dati.sh: si caricano su un database appena migrato.
-- Un account del Banco, tre operatori (uno revocato) e due OPT; schede di entrambi i tipi, una già rettificata;
-- finestre di rettifica diverse da quelle iniziali, figure professionali cambiate dal Banco (una nuova, una
-- disattivata), una scheda con due figure e l'avviso del primo completamento del terzo trimestre 2026.
-- I valori con apostrofo, lettere accentate e campi vuoti verificano che il passaggio tra i database li conservi.

insert into utenze_account (id, email, password_hash, nome, ruolo, stato, revocato_il) values
    ('10000000-0000-4000-8000-000000000001', 'banco@prova.test', null, 'Banco di prova', 'BANCO', 'ATTIVO', null),
    ('10000000-0000-4000-8000-000000000002', 'anna.esposito@prova.test', null, 'Anna Esposito',
        'OPERATORE', 'ATTIVO', null),
    ('10000000-0000-4000-8000-000000000003', 'nicolo.dangelo@prova.test', null, 'Nicolò D''Angelo',
        'OPERATORE', 'ATTIVO', null),
    ('10000000-0000-4000-8000-000000000004', 'ciro.russo@prova.test', null, 'Ciro Russo',
        'OPERATORE', 'REVOCATO', '2026-11-30 17:00:00+01'),
    ('10000000-0000-4000-8000-000000000005', 'opt.porta@prova.test', null, 'OPT Porta Aperta', 'OPT', 'ATTIVO', null),
    ('10000000-0000-4000-8000-000000000006', 'opt.vela@prova.test', null, 'OPT La Vela', 'OPT', 'ATTIVO', null);

insert into monitoraggio_schede (id, autore_id, tipo, anno, trimestre, inviata_il, numero_versione, rettificata_il,
        nome, cognome, codice_fiscale, luogo_nascita, data_nascita, tipologia_contratto, livello, costo_orario, ore,
        nuclei_incontrati, nuclei_servizi_pubblici, nuclei_servizi_privati, donne, uomini, eta_minori, eta_18_29,
        eta_30_64, eta_da_65, disabilita, paesi_terzi, stranieri_minoranze, senza_dimora) values
    ('20000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000002', 'OPERATORE', 2026, 2,
        '2026-07-03 10:15:00+02', 1, null,
        'Anna', 'Esposito', 'SPSNNA85M41F839X', 'Napoli', '1985-08-01',
        'FULL_TIME_INDETERMINATO', 'D1', 23.50, 120.00,
        10, 4, 3, 12, 9, 5, 4, 9, 3, 2, 3, 1, 0),
    ('20000000-0000-4000-8000-000000000002', '10000000-0000-4000-8000-000000000002', 'OPERATORE', 2026, 3,
        '2026-10-02 18:40:00+02', 2, '2026-10-20 09:00:00+02',
        'Anna', 'Esposito', 'SPSNNA85M41F839X', 'Napoli', '1985-08-01',
        'FULL_TIME_INDETERMINATO', 'D2', 24.75, 130.50,
        11, 5, 2, 10, 10, 6, 4, 7, 3, 1, 4, 2, 1),
    ('20000000-0000-4000-8000-000000000003', '10000000-0000-4000-8000-000000000003', 'OPERATORE', 2026, 3,
        '2026-10-03 12:05:30.123456+02', 1, null,
        'Nicolò', 'D''Angelo', 'DNGNCL90A01I208K', 'Sant''Anastasia', '1990-01-01',
        'CO_CO_CO', null, 30.00, 48.25,
        6, 2, 1, 4, 3, 0, 2, 4, 1, 0, 1, 0, 0),
    ('20000000-0000-4000-8000-000000000004', '10000000-0000-4000-8000-000000000004', 'OPERATORE', 2026, 2,
        '2026-07-10 09:00:00+02', 1, null,
        'Ciro', 'Russo', 'RSSCRI78S23L259T', 'Torre del Greco', '1978-11-23',
        'PART_TIME_DETERMINATO', 'C3', 19.00, 60.00,
        3, 1, 1, 2, 2, 1, 1, 1, 1, 0, 1, 1, 0),
    ('20000000-0000-4000-8000-000000000005', '10000000-0000-4000-8000-000000000005', 'OPT', 2026, 3,
        '2026-10-01 12:00:00+02', 1, null,
        null, null, null, null, null, null, null, null, null,
        25, 10, 8, 30, 28, 15, 12, 23, 8, 4, 9, 6, 3),
    ('20000000-0000-4000-8000-000000000006', '10000000-0000-4000-8000-000000000006', 'OPT', 2026, 3,
        '2026-10-04 08:30:00+02', 1, null,
        null, null, null, null, null, null, null, null, null,
        8, 3, 2, 9, 7, 3, 4, 7, 2, 1, 2, 2, 0);

-- Il Banco ha aggiunto una figura e disattivato il mediatore: l'elenco è alla seconda revisione.
insert into monitoraggio_figure (id, nome, posizione, attiva) values
    ('50000000-0000-4000-8000-000000000001', 'Educatrice d''àmbito', 4, true);
update monitoraggio_figure set attiva = false where id = '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0003';
update monitoraggio_elenco_figure set versione_record = 2;

-- Le ore di ogni scheda di un operatore sono la somma delle sue figure; Anna nel terzo trimestre ne dichiara due.
insert into monitoraggio_schede_figure (scheda_id, figura_id, ore) values
    ('20000000-0000-4000-8000-000000000001', '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0001', 120.00),
    ('20000000-0000-4000-8000-000000000002', '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0001', 100.50),
    ('20000000-0000-4000-8000-000000000002', '50000000-0000-4000-8000-000000000001', 30.00),
    ('20000000-0000-4000-8000-000000000003', '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0002', 48.25),
    ('20000000-0000-4000-8000-000000000004', '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0003', 60.00);

update monitoraggio_finestre_rettifica
   set correzioni_abilitate = true, scadenza_correzioni = '2026-12-31 23:59:59+01', versione_record = 3
 where tipo = 'OPERATORE';
update monitoraggio_finestre_rettifica
   set correzioni_abilitate = false, scadenza_correzioni = null, versione_record = 1
 where tipo = 'OPT';

-- PICUS ha già ricevuto il primo completamento del terzo trimestre (progressivo 1).
insert into comunicazioni_avvisi_operativi
        (id, destinatario_id, tipo, registrato_il, anno, trimestre, progressivo, letta_il, da_inviare) values
    ('30000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000001', 'SCHEDE_TRIMESTRE_COMPLETE',
        '2026-10-05 07:00:00+02', 2026, 3, 1, null, false);
