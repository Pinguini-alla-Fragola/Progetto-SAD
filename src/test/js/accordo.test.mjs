import test from 'node:test';
import assert from 'node:assert/strict';
import { preparaAccordo, motivoBloccoRifiuto } from '../../main/resources/static/js/accordo.js';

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

test('il rifiuto richiede l’ultimo diniego di ogni opzione e nessun contatto in attesa', () => {
    const opzione = { erogatore: { accountId: 'a', ambito: 'STESSO_COMUNE' } };
    const remoto = { erogatore: { accountId: 'a', ambito: 'CENTRO_PICUS_A_DISTANZA' } };
    const contatto = esito => ({ erogatoreId: 'a', ambito: 'STESSO_COMUNE', esito });
    assert.ok(motivoBloccoRifiuto([], [opzione]));
    assert.ok(motivoBloccoRifiuto([contatto('NON_DISPONIBILE'), contatto('DISPONIBILE')], [opzione]));
    assert.ok(motivoBloccoRifiuto([contatto('NON_DISPONIBILE')], [opzione, remoto]));
    assert.ok(motivoBloccoRifiuto([contatto('IN_ATTESA')], []));
    assert.equal(motivoBloccoRifiuto([contatto('DISPONIBILE'), contatto('NON_DISPONIBILE')], [opzione]), '');
    assert.equal(motivoBloccoRifiuto([], []), '');
});
