// #363-#366 · Voci, formati e quadrature della scheda trimestrale sul modello del committente.
import test from 'node:test';
import assert from 'node:assert/strict';
import {
    GRUPPI, campoDelModulo, chiaveTrimestre, descriviScheda, formattaData, formattaEuro, formattaImporto,
    leggiChiaveTrimestre, leggiDecimale, leggiIntero, mesiTrimestre, nomeTrimestre, nomeVoce, opzioneTrimestre,
    periodiApribili, quadrature, scriviDecimale, verificaEta
} from '../../main/resources/static/js/scheda-voci.js';

test('le voci seguono il modello e hanno i nomi delle colonne dei totali', () => {
    assert.deepEqual(GRUPPI.map(({ gruppo }) => gruppo), ['nuclei', 'destinatari', 'eta', 'diCui']);
    assert.deepEqual(GRUPPI.flatMap(({ voci }) => voci.map(({ voce }) => voce)), [
        'NUCLEI_INCONTRATI', 'NUCLEI_SERVIZI_PUBBLICI', 'NUCLEI_SERVIZI_PRIVATI', 'DONNE', 'UOMINI', 'ETA_MINORI',
        'ETA_18_29', 'ETA_30_64', 'ETA_DA_65', 'DISABILITA', 'PAESI_TERZI', 'STRANIERI_MINORANZE', 'SENZA_DIMORA']);
    assert.equal(GRUPPI[2].voci.at(-1).etichetta, '65 anni e più');
    assert.equal(nomeVoce('diCui', 'senzaDimora'), 'diCui-senzaDimora');
});

test('un trimestre ha il nome, i mesi e la chiave della scelta', () => {
    const terzo = { anno: 2026, numero: 3 };
    assert.equal(nomeTrimestre(terzo), '3º trimestre 2026');
    assert.equal(mesiTrimestre(terzo), 'Luglio, agosto e settembre');
    assert.equal(opzioneTrimestre(terzo), '3º trimestre 2026 · luglio–settembre');
    assert.equal(chiaveTrimestre(terzo), '2026-3');
    assert.deepEqual(leggiChiaveTrimestre('2026-3'), terzo);
    for (const sbagliata of ['2026-5', '26-3', '', null, '2026-3; drop']) assert.equal(leggiChiaveTrimestre(sbagliata), null);
});

test('si aprono solo l’ultimo trimestre concluso e quelli già inviati, raggruppati per anno', () => {
    const periodi = periodiApribili({ anno: 2026, numero: 3 }, [{ anno: 2026, numero: 1 }, { anno: 2025, numero: 4 }]);
    assert.deepEqual(periodi.anni, [2026, 2025]);
    assert.ok(periodi.apribile({ anno: 2026, numero: 3 }), 'l’ultimo concluso si compila');
    assert.ok(periodi.apribile({ anno: 2026, numero: 1 }), 'un trimestre inviato si riapre');
    assert.ok(!periodi.apribile({ anno: 2026, numero: 2 }), 'un trimestre passato mai inviato non si compila');
    assert.ok(!periodi.apribile({ anno: 2026, numero: 4 }), 'il trimestre in corso non si compila');
    assert.ok(periodi.inviato({ anno: 2025, numero: 4 }) && !periodi.inviato({ anno: 2026, numero: 3 }));
    assert.deepEqual(periodi.nellAnno(2025, 3), { anno: 2025, numero: 4 }, 'cambiando anno si va al più recente apribile');
    assert.deepEqual(periodi.nellAnno(2026, 1), { anno: 2026, numero: 1 });
    assert.deepEqual(periodi.nellAnno(2024, 1), { anno: 2026, numero: 3 }, 'un anno senza trimestri torna all’ultimo');
    assert.deepEqual(periodiApribili({ anno: 2026, numero: 3 }).anni, [2026]);
});

test('con le rettifiche aperte si recuperano i trimestri passati senza scheda, mai quello in corso', () => {
    const periodi = periodiApribili({ anno: 2026, numero: 3 }, [{ anno: 2026, numero: 1 }], { anno: 2024, numero: 1 });
    assert.deepEqual(periodi.anni, [2026, 2025, 2024]);
    assert.ok(periodi.apribile({ anno: 2026, numero: 2 }), 'il trimestre saltato si recupera');
    assert.ok(periodi.apribile({ anno: 2024, numero: 1 }));
    assert.ok(!periodi.apribile({ anno: 2023, numero: 4 }), 'prima del primo trimestre rendicontabile no');
    assert.ok(!periodi.apribile({ anno: 2026, numero: 4 }), 'il trimestre in corso no');
    assert.ok(!periodi.inviato({ anno: 2026, numero: 2 }));
    assert.deepEqual(periodi.nellAnno(2025, 2), { anno: 2025, numero: 2 });
});

test('gli interi si leggono anche con il punto delle migliaia; il resto non è un intero', () => {
    assert.equal(leggiIntero(''), null);
    assert.equal(leggiIntero('  '), null);
    assert.equal(leggiIntero('0'), 0);
    assert.equal(leggiIntero(' 24 '), 24);
    assert.equal(leggiIntero('1.056'), 1056);
    assert.equal(leggiIntero('12.345.678'), 12345678);
    for (const sbagliato of ['1,5', '1.5', '-3', '1e3', 'dodici', '1.05']) assert.ok(Number.isNaN(leggiIntero(sbagliato)), sbagliato);
});

test('i decimali si leggono con la virgola o con il punto, e «1.056» resta mille e cinquantasei', () => {
    assert.equal(leggiDecimale(''), null);
    assert.equal(leggiDecimale('126,5'), 126.5);
    assert.equal(leggiDecimale('126.5'), 126.5);
    assert.equal(leggiDecimale('18,40'), 18.4);
    assert.equal(leggiDecimale('1.056'), 1056);
    assert.equal(leggiDecimale('1.056,25'), 1056.25);
    assert.equal(leggiDecimale('2208'), 2208);
    for (const sbagliato of ['12,3,4', '€ 12', '-1', '1,2.3', 'ore']) assert.ok(Number.isNaN(leggiDecimale(sbagliato)), sbagliato);
    assert.equal(scriviDecimale(18.4), '18,4');
    assert.equal(scriviDecimale(null), '');
});

test('le quadrature aspettano tutti i numeri del gruppo e confrontano le fasce con donne più uomini', () => {
    const parziale = quadrature({ destinatari: { donne: 31, uomini: null }, eta: { minori: 12 } });
    assert.deepEqual(parziale, { destinatari: null, eta: 12 });
    assert.equal(verificaEta(parziale), null);
    const giusta = quadrature({ destinatari: { donne: 31, uomini: 27 }, eta: { minori: 12, da18a29: 9, da30a64: 29, da65: 8 } });
    assert.deepEqual(verificaEta(giusta), { valida: true, testo: 'Le fasce d’età fanno 58, come donne più uomini.' });
    const sbagliata = quadrature({ destinatari: { donne: 1031, uomini: 27 }, eta: { minori: 12, da18a29: 9, da30a64: 27, da65: 8 } });
    assert.deepEqual(verificaEta(sbagliata),
        { valida: false, testo: 'Le fasce d’età fanno 56: devono fare 1.058, come donne più uomini.' });
    assert.deepEqual(quadrature({ destinatari: { donne: Number.NaN, uomini: 2 }, eta: {} }), { destinatari: null, eta: null });
});

test('ogni campo segnalato dal server trova il suo controllo; il resto va accanto all’invio', () => {
    assert.equal(campoDelModulo('attivita.nuclei.incontrati'), 'nuclei-incontrati');
    assert.equal(campoDelModulo('attivita.diCui.paesiTerzi'), 'diCui-paesiTerzi');
    assert.equal(campoDelModulo('inquadramento.costoOrario'), 'costoOrario');
    assert.equal(campoDelModulo('figure'), 'figure', 'un errore sull’elenco delle figure va sul suo gruppo');
    assert.equal(campoDelModulo('figure[0].figura'), 'figura-0');
    assert.equal(campoDelModulo('figure[12].ore'), 'ore-12');
    assert.equal(campoDelModulo('figure[1]'), 'figura-1', 'una voce scritta male va sulla scelta della sua figura');
    assert.equal(campoDelModulo('anno'), 'invio');
    assert.equal(campoDelModulo('trimestre'), 'invio');
    for (const altro of ['attivita', 'attivita.nuclei', 'inquadramento', 'scheda', 'versione', 'a.b.c.d', 'ore',
        'figure[x].ore', 'figure[0].nome']) {
        assert.equal(campoDelModulo(altro), 'invio', altro);
    }
});

test('importi e date si scrivono all’italiana', () => {
    assert.equal(formattaEuro(18.4), '18,40 €');
    assert.equal(formattaEuro(null), '—');
    assert.equal(formattaImporto(19464.800000000003), '19.464,80');
    assert.equal(formattaData('1985-08-01'), '1 agosto 1985');
    assert.equal(formattaData(null), '—');
});

const ATTIVITA = {
    nuclei: { incontrati: 24, serviziPubblici: 9, serviziPrivati: 3 },
    destinatari: { donne: 31, uomini: 27 },
    eta: { minori: 12, da18a29: 9, da30a64: 29, da65: 8 },
    diCui: { disabilita: 4, paesiTerzi: 6, stranieriMinoranze: 9, senzaDimora: 2 }
};

test('la scheda di un operatore si legge con dati personali, inquadramento, figure con le ore e attività', () => {
    const gruppi = descriviScheda({
        anagrafica: { nome: 'Marco', cognome: 'Esposito', codiceFiscale: 'SPSMRC85M01F839K' },
        inquadramento: { luogoNascita: 'Napoli', dataNascita: '1985-08-01', contratto: 'PART_TIME_INDETERMINATO',
            livello: 'D1', costoOrario: 18.4 },
        figure: [{ figura: 'f-1', nome: 'Psicologo', ore: 90 }, { figura: 'f-2', nome: 'Educatore professionale', ore: 36.5 }],
        ore: 126.5,
        attivita: ATTIVITA
    });
    assert.deepEqual(gruppi.map(({ titolo }) => titolo), ['Dati personali', 'Inquadramento', 'Figure professionali e ore',
        'Nuclei familiari', 'Destinatari finali', 'Età', 'Di cui']);
    assert.deepEqual(gruppi[0].voci, [['Codice fiscale', 'SPSMRC85M01F839K'], ['Nato a', 'Napoli'], ['Il', '1 agosto 1985']]);
    assert.deepEqual(gruppi[1].voci, [['Contratto', 'Dipendente part-time, indeterminato'], ['Livello', 'D1'],
        ['Costo orario lordo', '18,40 €']]);
    assert.deepEqual(gruppi[2].voci, [['Psicologo', '90'], ['Educatore professionale', '36,5'],
        ['Ore nel trimestre', '126,5']], 'le figure nell’ordine della scheda, poi la loro somma');
    assert.deepEqual(gruppi[4].voci, [['Donne', '31'], ['Uomini', '27'], ['Totale', '58']]);
});

test('la scheda di un’OPT ha solo l’attività, e un livello assente si legge come trattino', () => {
    const gruppi = descriviScheda({ anagrafica: null, inquadramento: null, ore: null, attivita: ATTIVITA });
    assert.deepEqual(gruppi.map(({ titolo }) => titolo), ['Nuclei familiari', 'Destinatari finali', 'Età', 'Di cui']);
    const operatore = descriviScheda({ anagrafica: { codiceFiscale: 'X' }, inquadramento: { livello: null }, attivita: ATTIVITA });
    assert.deepEqual(operatore[1].voci[1], ['Livello', '—']);
    assert.deepEqual(operatore[2].voci, [['Ore nel trimestre', '—']], 'senza figure resta solo la somma');
});
