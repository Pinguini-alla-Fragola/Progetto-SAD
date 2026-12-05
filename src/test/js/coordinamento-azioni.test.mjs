/**
 * I comandi di coordinamento del dettaglio seguono le azioni che il server calcola per l'account
 * (data-azioni), non il codice di stato della pratica: lo stato scritto nella pagina viene ignorato.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { avviaCoordinamento } from '../../main/resources/static/js/coordinamento-richiesta.js';

function preparaPagina(t, { azioni, stato, risposte = () => [] }) {
    const nodi = new Map([
        ['coordinamento-azioni', new NodoFinto('div', { id: 'coordinamento-azioni' })],
        ['coordinamento-esito', new NodoFinto('p', { id: 'coordinamento-esito' })]
    ]);
    const chiamate = [];
    const originali = Object.fromEntries(['document', 'fetch', 'location']
        .map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));
    Object.defineProperty(globalThis, 'document', {
        configurable: true,
        writable: true,
        value: { getElementById: id => nodi.get(id) ?? null, createElement: tag => new NodoFinto(tag) }
    });
    Object.defineProperty(globalThis, 'location', {
        configurable: true,
        writable: true,
        value: { pathname: '/richieste/rich-1', search: '' }
    });
    Object.defineProperty(globalThis, 'fetch', {
        configurable: true,
        writable: true,
        value: async url => { chiamate.push(url); return Response.json(risposte(url)); }
    });
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    const pagina = new NodoFinto('main', { id: 'contenuto' });
    pagina.dataset = { richiestaId: 'rich-1', stato, azioni, banco: 'true', misura: 'M01', opt: 'OPT' };
    return { pagina, nodi, chiamate };
}

test('la presa in carico compare solo se il server la consente', async t => {
    const { pagina, nodi, chiamate } = preparaPagina(t, { azioni: 'PRENDI_IN_CARICO ANNULLA', stato: 'CREATA' });

    await avviaCoordinamento(pagina);

    const pulsanti = nodi.get('coordinamento-azioni').children;
    assert.deepEqual(pulsanti.map(p => p.textContent), ['Prendi in carico']);
    assert.deepEqual(chiamate, []);
});

test('con la conferma ammessa la pagina invita a registrare l’accordo', async t => {
    const { pagina, nodi, chiamate } = preparaPagina(t, { azioni: 'CONFERMA RIFIUTA ANNULLA', stato: 'IN_PROGRAMMAZIONE' });

    await avviaCoordinamento(pagina);

    assert.match(nodi.get('coordinamento-esito').textContent, /registra l’accordo/);
    assert.equal(nodi.get('coordinamento-azioni').children.length, 0);
    assert.deepEqual(chiamate, []);
});

test('senza comandi di coordinamento non parte nulla, qualunque sia lo stato scritto', async t => {
    for (const stato of ['CREATA', 'PRESA_IN_CARICO', 'IN_PROGRAMMAZIONE']) {
        await t.test(stato, async t2 => {
            const { pagina, nodi, chiamate } = preparaPagina(t2, { azioni: 'ANNULLA', stato });

            await avviaCoordinamento(pagina);

            assert.equal(nodi.get('coordinamento-azioni').children.length, 0);
            assert.equal(nodi.get('coordinamento-esito').textContent, '');
            assert.deepEqual(chiamate, []);
        });
    }
});

test('con un contatto in attesa il ritiro compare solo se il server lo consente', async t => {
    const contatti = [{ id: 'c1', erogatoreId: 'e1', ambito: 'STESSO_COMUNE', esito: 'IN_ATTESA' }];
    const risposte = url => (url.endsWith('/contatti') ? contatti : []);
    for (const [azioni, atteso] of [['INTERPELLA RITIRA_CONTATTO ASSEGNA RIFIUTA ANNULLA', true], ['INTERPELLA ASSEGNA RIFIUTA ANNULLA', false]]) {
        await t.test(atteso ? 'consentito' : 'non consentito', async t2 => {
            const { pagina, nodi } = preparaPagina(t2, { azioni, stato: 'PRESA_IN_CARICO', risposte });

            await avviaCoordinamento(pagina);

            const testi = nodi.get('coordinamento-azioni').children.map(p => p.textContent);
            assert.equal(testi.includes('Ritira contatto'), atteso);
            assert.match(nodi.get('coordinamento-esito').textContent, /In attesa della risposta/);
        });
    }
});

test('senza contatti in attesa il ritiro non compare', async t => {
    const contatti = [{ id: 'c1', erogatoreId: 'e1', ambito: 'STESSO_COMUNE', esito: 'RITIRATO' }];
    const { pagina, nodi } = preparaPagina(t, {
        azioni: 'INTERPELLA RITIRA_CONTATTO ASSEGNA RIFIUTA ANNULLA', stato: 'PRESA_IN_CARICO',
        risposte: url => (url.endsWith('/contatti') ? contatti : [])
    });

    await avviaCoordinamento(pagina);

    assert.ok(!nodi.get('coordinamento-azioni').children.some(p => p.textContent === 'Ritira contatto'));
});
