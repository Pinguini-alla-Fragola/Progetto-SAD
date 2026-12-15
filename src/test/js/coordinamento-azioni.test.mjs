/**
 * I comandi di coordinamento del dettaglio seguono le azioni che il server calcola per l'account
 * (data-azioni), non il codice di stato della pratica: lo stato scritto nella pagina viene ignorato.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto, OpzioneFinta } from './supporto/dom-finto.mjs';
import { attendiChe, prossimoGiro, sostituisciGlobali } from './supporto/ambiente.mjs';
import { avviaCoordinamento } from '../../main/resources/static/js/coordinamento-richiesta.js';

function preparaPagina(t, { azioni, stato, risposte = () => [] }) {
    const nodi = new Map([
        ['coordinamento-azioni', new NodoFinto('div', { id: 'coordinamento-azioni' })],
        ['coordinamento-esito', new NodoFinto('p', { id: 'coordinamento-esito' })]
    ]);
    const chiamate = [];
    sostituisciGlobali(t, {
        document: {
            body: new NodoFinto('body'),
            getElementById: id => nodi.get(id) ?? null,
            createElement: tag => new NodoFinto(tag),
            createElementNS: (_, tag) => new NodoFinto(tag)
        },
        // Il filtro dell'elenco degli erogatori costruisce le sue voci con il costruttore del browser.
        Option: OpzioneFinta,
        location: { pathname: '/richieste/rich-1', search: '' },
        fetch: async url => { chiamate.push(url); return Response.json(risposte(url)); }
    });
    const pagina = new NodoFinto('main', { id: 'contenuto' });
    pagina.dataset = { richiestaId: 'rich-1', stato, azioni, banco: 'true', misura: 'M01', opt: 'OPT Alfa' };
    return { pagina, nodi, chiamate };
}

/** Un contatto in attesa di risposta dall'erogatore e1, unico candidato della richiesta. */
const CONTATTO_IN_ATTESA = [{ id: 'c1', erogatoreId: 'e1', ambito: 'STESSO_COMUNE', esito: 'IN_ATTESA' }];
const CANDIDATI = [{ erogatore: {
    accountId: 'e1', ambito: 'STESSO_COMUNE', nomeVisualizzato: 'Operatore Uno', tipo: 'INTERNO_BANCO', comuneCodice: 'napoli'
} }];
const conContattoInAttesa = url => (url.endsWith('/contatti') ? CONTATTO_IN_ATTESA : url.endsWith('/candidati') ? CANDIDATI : []);

test('la presa in carico compare solo se il server la consente', async t => {
    const { pagina, nodi, chiamate } = preparaPagina(t, { azioni: 'PRENDI_IN_CARICO ANNULLA', stato: 'CREATA' });

    await avviaCoordinamento(pagina);

    const pulsanti = nodi.get('coordinamento-azioni').children;
    assert.deepEqual(pulsanti.map(p => p.textContent), ['Prendi in carico']);
    assert.deepEqual(chiamate, []);
});

test('con la conferma ammessa il coordinamento non aggiunge nulla: il passo lo scrive lo scambio delle proposte', async t => {
    const { pagina, nodi, chiamate } = preparaPagina(t, { azioni: 'CONFERMA RIFIUTA ANNULLA', stato: 'IN_PROGRAMMAZIONE' });

    await avviaCoordinamento(pagina);

    assert.equal(nodi.get('coordinamento-esito').textContent, '');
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

test('con un contatto in attesa il ritiro compare sulla riga dell’erogatore solo se il server lo consente', async t => {
    for (const [azioni, atteso] of [['INTERPELLA RITIRA_CONTATTO ASSEGNA RIFIUTA ANNULLA', true], ['INTERPELLA ASSEGNA RIFIUTA ANNULLA', false]]) {
        await t.test(atteso ? 'consentito' : 'non consentito', async t2 => {
            const { pagina, nodi } = preparaPagina(t2, { azioni, stato: 'PRESA_IN_CARICO', risposte: conContattoInAttesa });
            nodi.set('candidati', new NodoFinto('div', { id: 'candidati' }));

            await avviaCoordinamento(pagina);

            const [riga] = nodi.get('candidati').querySelectorAll('.erogatore');
            const pulsanti = riga.querySelectorAll('button').map(p => p.textContent);
            assert.deepEqual(pulsanti, atteso ? ['Ritira'] : [], 'con una risposta in attesa non si chiede ad altri');
            assert.match(nodi.get('coordinamento-esito').textContent, /In attesa della risposta di Operatore Uno/);
        });
    }
});

test('dopo il caricamento dei contatti l’esito esce dall’attesa con il prossimo passo, in testo semplice', async t => {
    const casi = [
        ['elenco vuoto', () => [], 'Nessun erogatore compatibile al momento.'],
        ['contatto in attesa', conContattoInAttesa, /^In attesa della risposta di Operatore Uno/]
    ];
    for (const [nome, risposte, atteso] of casi) {
        await t.test(nome, async t2 => {
            const { pagina, nodi } = preparaPagina(t2, {
                azioni: 'INTERPELLA RITIRA_CONTATTO ASSEGNA RIFIUTA ANNULLA', stato: 'PRESA_IN_CARICO', risposte
            });
            nodi.set('candidati', new NodoFinto('div', { id: 'candidati' }));
            const esito = nodi.get('coordinamento-esito');

            const avvio = avviaCoordinamento(pagina);
            assert.equal(esito.getAttribute('aria-busy'), 'true', 'durante la lettura i puntini dell’attesa');
            await avvio;

            assert.match(esito.textContent, atteso instanceof RegExp ? atteso : new RegExp(`^${atteso}$`));
            assert.equal(esito.getAttribute('aria-busy'), null, 'l’attesa è chiusa');
            assert.equal(esito.classList.contains('picus-riuscito'), false, 'il prossimo passo non è una conferma');
            assert.equal(esito.classList.contains('picus-errore'), false);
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

/** Il dialog di conferma aperto: domanda, conseguenze e pulsanti, come li legge chi usa uno screen reader. */
async function dialogAperto() {
    await attendiChe(() => document._dialog, 'dialog di conferma aperto');
    const dialog = document._dialog;
    const testo = attributo => dialog.querySelector('#' + dialog.getAttribute(attributo)).textContent;
    return {
        dialog,
        domanda: testo('aria-labelledby'),
        conseguenze: testo('aria-describedby'),
        pulsanti: dialog.querySelectorAll('button').map(p => [p.textContent, p.className])
    };
}

test('«Prendi in carico» chiede conferma con l’OPT richiedente; «Indietro» non cambia nulla', async t => {
    const { pagina, nodi, chiamate } = preparaPagina(t, { azioni: 'PRENDI_IN_CARICO ANNULLA', stato: 'CREATA' });
    await avviaCoordinamento(pagina);
    const [prendi] = nodi.get('coordinamento-azioni').children;

    prendi.dispatchEvent({ type: 'click' });
    const { dialog, domanda, conseguenze, pulsanti } = await dialogAperto();

    assert.equal(domanda, 'Prendere in carico la richiesta?');
    assert.equal(conseguenze, 'La richiesta di OPT Alfa passa a Presa in carico: potrai chiedere la disponibilità agli erogatori.');
    assert.deepEqual(pulsanti, [['Indietro', 'btn btn-secondary'], ['Prendi in carico', 'btn btn-primary']]);
    dialog.returnValue = 'annulla';
    dialog.dispatchEvent({ type: 'close' });
    await prossimoGiro();
    assert.deepEqual(chiamate, [], 'senza conferma nessuna presa in carico');
});

test('«Ritira» sulla riga dell’erogatore chiede conferma con il suo nome, con l’azione non rossa', async t => {
    const { pagina, nodi, chiamate } = preparaPagina(t, {
        azioni: 'INTERPELLA RITIRA_CONTATTO ASSEGNA RIFIUTA ANNULLA', stato: 'PRESA_IN_CARICO', risposte: conContattoInAttesa
    });
    nodi.set('candidati', new NodoFinto('div', { id: 'candidati' }));
    await avviaCoordinamento(pagina);
    const letture = chiamate.length;
    const [ritira] = nodi.get('candidati').querySelector('.erogatore').querySelectorAll('button');

    ritira.dispatchEvent({ type: 'click' });
    const { dialog, domanda, conseguenze, pulsanti } = await dialogAperto();

    assert.equal(domanda, 'Ritirare la richiesta di disponibilità?');
    assert.equal(conseguenze, 'Operatore Uno non potrà più rispondere.');
    assert.deepEqual(pulsanti, [['Indietro', 'btn btn-secondary'], ['Ritira', 'btn btn-primary']]);
    dialog.returnValue = 'annulla';
    dialog.dispatchEvent({ type: 'close' });
    await prossimoGiro();
    assert.equal(chiamate.length, letture, 'senza conferma il ritiro non parte');
});
