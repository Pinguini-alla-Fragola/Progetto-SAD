/**
 * Riepilogo dei comuni sulla mappa del Banco: un operatore che lavora in più comuni vicini alla richiesta conta in
 * ognuno, ma una volta sola nei totali.
 */
import test from 'node:test';
import assert from 'node:assert/strict';

import { chiaviComuniErogatore, riepilogaTerritoriCandidati } from '../../main/resources/static/js/mappa-dati.js';

const candidato = (accountId, comuneCodice, ambito, altriComuni) => ({
    erogatore: { accountId, nomeVisualizzato: 'Erogatore ' + accountId, tipo: 'ESTERNO_PAGATO_BANCO', comuneCodice, ambito, altriComuni },
    caricoAppuntamenti: 0
});

test('le chiavi dei comuni di un erogatore partono da quello che lo rende compatibile, senza ripetizioni', () => {
    assert.deepEqual(chiaviComuniErogatore({ comuneCodice: 'napoli', altriComuni: ['portici', ' napoli ', ''] }),
        ['napoli', 'portici']);
    assert.deepEqual(chiaviComuniErogatore({ comuneCodice: 'portici' }), ['portici']);
    assert.deepEqual(chiaviComuniErogatore({ comuneCodice: 'portici', altriComuni: null }), ['portici']);
    assert.deepEqual(chiaviComuniErogatore(undefined), []);
});

test('un operatore su più comuni conta in ogni suo comune e una volta nei totali', () => {
    const riepilogo = riepilogaTerritoriCandidati({
        comuneCodice: 'napoli',
        comuneNome: 'Napoli',
        candidati: [
            candidato('e1', 'napoli', 'STESSO_COMUNE', ['portici', 'pozzuoli']),
            candidato('e2', 'portici', 'COMUNE_LIMITROFO'),
            candidato('e1', 'napoli', 'CENTRO_PICUS_A_DISTANZA')
        ],
        contatti: [{ erogatoreId: 'e1', ambito: 'STESSO_COMUNE', esito: 'DISPONIBILE' }]
    });

    assert.equal(riepilogo.localiTotali, 2);
    assert.equal(riepilogo.remotiTotali, 1);
    assert.equal(riepilogo.confermatiLocaliTotali, 1);
    const perComune = Object.fromEntries([...riepilogo.mappaPerChiave].map(([chiave, voce]) =>
        [chiave, voce.locali.map(l => l.candidato.erogatore.accountId)]));
    assert.deepEqual(perComune, { napoli: ['e1'], portici: ['e1', 'e2'], pozzuoli: ['e1'] });
    assert.equal(riepilogo.mappaPerChiave.get('portici').confermati, 1);
    assert.equal(riepilogo.mappaPerChiave.get('portici').daVerificare, 1);
});
