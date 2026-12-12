/**
 * Comuni di lavoro di un operatore nell'elenco dei candidati e nel pannello della mappa: «Lavora anche a …» dice dove
 * altro lavora, vicino alla richiesta.
 */
import test from 'node:test';
import assert from 'node:assert/strict';

import { altriComuniErogatore, metaVoceMappa } from '../../main/resources/static/js/coordinamento-richiesta.js';

const comuni = new Map([['napoli', 'Napoli'], ['portici', 'Portici'], ['pozzuoli', 'Pozzuoli']]);
const operatore = (ambito, comuneCodice, altriComuni = []) =>
    ({ accountId: 'e1', tipo: 'ESTERNO_PAGATO_BANCO', ambito, comuneCodice, altriComuni });

test('la riga del candidato dice gli altri comuni vicini in cui lavora, con la congiunzione italiana', () => {
    assert.equal(altriComuniErogatore(operatore('STESSO_COMUNE', 'napoli', ['portici', 'pozzuoli']), comuni),
        'Lavora anche a Portici e Pozzuoli');
    assert.equal(altriComuniErogatore(operatore('STESSO_COMUNE', 'napoli', ['portici']), comuni),
        'Lavora anche a Portici');
    assert.equal(altriComuniErogatore(operatore('STESSO_COMUNE', 'napoli'), comuni), '');
    assert.equal(altriComuniErogatore({ ...operatore('STESSO_COMUNE', 'napoli'), altriComuni: undefined }, comuni), '');
});

test('sulla mappa il comune che rende compatibile dice l’ambito, gli altri solo dove altro lavora', () => {
    const e = operatore('STESSO_COMUNE', 'napoli', ['portici', 'pozzuoli']);

    assert.equal(metaVoceMappa(e, 'napoli', comuni), 'Stesso comune · lavora anche a Portici e Pozzuoli');
    assert.equal(metaVoceMappa(e, 'portici', comuni), 'Lavora anche a Napoli e Pozzuoli');
    assert.equal(metaVoceMappa(operatore('COMUNE_LIMITROFO', 'portici'), 'portici', comuni), 'Comune limitrofo');
    assert.equal(metaVoceMappa(operatore('COMUNE_LIMITROFO', 'portici'), undefined, comuni), 'Comune limitrofo',
        'sull’icona del Banco la voce non ha un comune');
    assert.equal(metaVoceMappa(operatore('CENTRO_PICUS_A_DISTANZA', 'napoli', ['portici']), undefined, comuni),
        'A distanza');
});
