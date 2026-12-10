import test from 'node:test';
import assert from 'node:assert/strict';
import { preparaAccordo, motivoBloccoRifiuto, riassuntoAccordo } from '../../main/resources/static/js/accordo.js';

test('invia data e ora come sono scritte, in ora di Roma, e solo i campi della modalità scelta', () => {
    const dati = { modalita: 'IN_PRESENZA', dataOra: '2026-12-03T10:30', luogo: ' Sede ',
        nomeReferente: ' Nome ', cognomeReferente: ' Referente ', telefonoReferente: '+39 081 0000000', link: 'https://example.test' };
    const presenza = preparaAccordo(dati);
    assert.equal(presenza.dataOra, '2026-12-03T10:30');
    assert.equal(presenza.luogo, 'Sede');
    assert.equal('link' in presenza, false);
    const remoto = preparaAccordo({ ...dati, modalita: 'A_DISTANZA' });
    assert.deepEqual(Object.keys(remoto).sort(), ['dataOra', 'link', 'modalita']);
});

test('rifiuta date non valide senza inviare il comando', () => {
    assert.throws(() => preparaAccordo({ modalita: 'A_DISTANZA', dataOra: '' }), e => !!e.campi.dataOra);
    assert.throws(() => preparaAccordo({ modalita: 'A_DISTANZA', dataOra: '2026-02-30T12:00' }), e => !!e.campi.dataOra);
});

test('controlla data e ora sul calendario di Roma, qualunque sia il fuso del dispositivo', () => {
    const precedente = process.env.TZ;
    try {
        for (const fuso of ['Europe/Rome', 'UTC', 'America/New_York', 'Asia/Tokyo']) {
            process.env.TZ = fuso;
            assert.equal(preparaAccordo({ modalita: 'A_DISTANZA', dataOra: '2026-07-03T10:30' }).dataOra, '2026-07-03T10:30', fuso);
            // Le 2:30 del 29 marzo 2026 non esistono a Roma; quelle dell'8 marzo sì, anche se mancano a New York.
            assert.throws(() => preparaAccordo({ modalita: 'A_DISTANZA', dataOra: '2026-03-29T02:30' }), e => !!e.campi.dataOra, fuso);
            assert.equal(preparaAccordo({ modalita: 'A_DISTANZA', dataOra: '2026-03-08T02:30' }).dataOra, '2026-03-08T02:30', fuso);
        }
    } finally {
        if (precedente === undefined) delete process.env.TZ;
        else process.env.TZ = precedente;
    }
});

test('con una proposta accettata parte il suo istante esatto, non la data e l’ora di Roma (#480)', () => {
    const precedente = process.env.TZ;
    try {
        for (const fuso of ['Europe/Rome', 'UTC', 'America/New_York']) {
            process.env.TZ = fuso;
            const corpo = preparaAccordo({ modalita: 'IN_PRESENZA', istante: '2027-10-31T01:30:45Z',
                dataOra: '2027-10-31T02:30', luogo: 'Sede', nomeReferente: 'Anna', cognomeReferente: 'Rossi',
                telefonoReferente: '081 0000000' });
            assert.equal(corpo.dataOra, '2027-10-31T01:30:45Z', fuso);
            assert.equal(riassuntoAccordo(corpo), 'Domenica 31 ott, 02:30 in Sede.', fuso);
        }
    } finally {
        if (precedente === undefined) delete process.env.TZ;
        else process.env.TZ = precedente;
    }
    assert.throws(() => preparaAccordo({ modalita: 'A_DISTANZA', istante: '2027-10-31T02:30', dataOra: '' }),
        e => !!e.campi.dataOra, 'l’istante senza fuso non è quello di una proposta');
});

test('senza proposta accettata il luogo in presenza si controlla prima del dialog di conferma (#479)', () => {
    assert.throws(() => preparaAccordo({ modalita: 'IN_PRESENZA', istante: '', dataOra: '2030-04-01T10:00', luogo: '  ' }),
        e => !!e.campi.luogo && !e.campi.dataOra);
    assert.throws(() => preparaAccordo({ modalita: 'IN_PRESENZA', dataOra: '', luogo: '' }),
        e => !!e.campi.luogo && !!e.campi.dataOra, 'gli errori si mostrano insieme');
    const corpo = preparaAccordo({ modalita: 'IN_PRESENZA', istante: '', dataOra: '2030-04-01T10:00', luogo: ' Sede ' });
    assert.equal(corpo.dataOra, '2030-04-01T10:00');
    assert.equal(riassuntoAccordo(corpo), 'Lunedì 1 apr, 10:00 in Sede.');
    assert.equal(preparaAccordo({ modalita: 'A_DISTANZA', dataOra: '2030-04-01T10:00', link: 'https://example.test' }).link,
        'https://example.test');
});

test('il motivo del blocco del rifiuto è quello del server', () => {
    const comandi = motivo => ({ azioni: [{ azione: 'ANNULLA', motivoBlocco: null }, { azione: 'RIFIUTA', motivoBlocco: motivo }] });
    assert.equal(motivoBloccoRifiuto(comandi('Attendi la risposta al contatto ancora aperto.')),
        'Attendi la risposta al contatto ancora aperto.');
    assert.equal(motivoBloccoRifiuto(comandi(null)), '');
    assert.equal(motivoBloccoRifiuto({ azioni: [] }), '');
    assert.equal(motivoBloccoRifiuto(null), '');
});

test('la conferma rimanda la revisione delle proposte letta', () => {
    const dati = { modalita: 'A_DISTANZA', dataOra: '2030-04-01T10:00', link: 'https://example.test' };
    assert.equal(preparaAccordo({ ...dati, revisione: '3' }).revisione, 3);
    assert.equal('revisione' in preparaAccordo({ ...dati, revisione: '' }), false);
    assert.equal('revisione' in preparaAccordo(dati), false);
});
