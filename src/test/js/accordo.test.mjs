import test from 'node:test';
import assert from 'node:assert/strict';
import { preparaAccordo, motivoBloccoRifiuto, riassuntoAccordo } from '../../main/resources/static/js/accordo.js';

/** Esegue la verifica con il dispositivo in ciascun fuso indicato e ripristina il fuso di prima alla fine del test. */
function inOgniFuso(t, fusi, verifica) {
    const precedente = process.env.TZ;
    t.after(() => {
        if (precedente === undefined) delete process.env.TZ;
        else process.env.TZ = precedente;
    });
    for (const fuso of fusi) {
        process.env.TZ = fuso;
        verifica(fuso);
    }
}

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

test('controlla data e ora sul calendario di Roma, qualunque sia il fuso del dispositivo', t => {
    inOgniFuso(t, ['Europe/Rome', 'UTC', 'America/New_York', 'Asia/Tokyo'], fuso => {
        assert.equal(preparaAccordo({ modalita: 'A_DISTANZA', dataOra: '2026-07-03T10:30' }).dataOra, '2026-07-03T10:30', fuso);
        // Le 2:30 del 29 marzo 2026 non esistono a Roma; quelle dell'8 marzo sì, anche se mancano a New York.
        assert.throws(() => preparaAccordo({ modalita: 'A_DISTANZA', dataOra: '2026-03-29T02:30' }), e => !!e.campi.dataOra, fuso);
        assert.equal(preparaAccordo({ modalita: 'A_DISTANZA', dataOra: '2026-03-08T02:30' }).dataOra, '2026-03-08T02:30', fuso);
    });
});

test('con una proposta accettata parte il suo istante esatto, non la data e l’ora di Roma (#480)', t => {
    inOgniFuso(t, ['Europe/Rome', 'UTC', 'America/New_York'], fuso => {
        const corpo = preparaAccordo({ modalita: 'IN_PRESENZA', istante: '2027-10-31T01:30:45Z',
            dataOra: '2027-10-31T02:30', luogo: 'Sede', nomeReferente: 'Anna', cognomeReferente: 'Rossi',
            telefonoReferente: '081 0000000' });
        assert.equal(corpo.dataOra, '2027-10-31T01:30:45Z', fuso);
        assert.equal(riassuntoAccordo(corpo), 'Domenica 31 ott, 02:30 in Sede.', fuso);
    });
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

test('il rifiuto richiede l’ultimo diniego di ogni opzione e nessun contatto in attesa', () => {
    const opzione = { erogatore: { accountId: 'a', ambito: 'STESSO_COMUNE' } };
    const remoto = { erogatore: { accountId: 'a', ambito: 'CENTRO_PICUS_A_DISTANZA' } };
    const contatto = esito => ({ erogatoreId: 'a', ambito: 'STESSO_COMUNE', esito });
    assert.ok(motivoBloccoRifiuto([], [opzione]), 'un’opzione mai contattata blocca');
    assert.ok(motivoBloccoRifiuto([contatto('NON_DISPONIBILE'), contatto('DISPONIBILE')], [opzione]),
        'conta l’ultima risposta, qui disponibile');
    assert.ok(motivoBloccoRifiuto([contatto('NON_DISPONIBILE')], [opzione, remoto]), 'l’opzione a distanza manca');
    assert.ok(motivoBloccoRifiuto([contatto('IN_ATTESA')], []), 'un contatto in attesa blocca');
    assert.equal(motivoBloccoRifiuto([contatto('DISPONIBILE'), contatto('NON_DISPONIBILE')], [opzione]), '',
        'l’ultima risposta è un diniego');
    assert.equal(motivoBloccoRifiuto([], []), '', 'senza opzioni né contatti il rifiuto è libero');
});
