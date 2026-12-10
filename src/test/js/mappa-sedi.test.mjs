import test from 'node:test';
import assert from 'node:assert/strict';
import { prossimoGiro } from './supporto/ambiente.mjs';

import { CENTRO_PICUS, raggruppaSedi, statoGruppo, distanziaSovrapposti, urlPosizioniOpt,
    caricaPosizioniOpt, OPT_PER_BLOCCO_POSIZIONI, BLOCCHI_POSIZIONI_IN_PARALLELO } from '../../main/resources/static/js/mappa-sedi.js';

const candidato = (accountId, tipo, comuneCodice, ambito = 'STESSO_COMUNE') => ({
    erogatore: { accountId, nomeVisualizzato: 'Erogatore ' + accountId, tipo, comuneCodice, ambito },
    caricoAppuntamenti: 0
});

const comuni = new Map([
    ['napoli', { codiceIstat: '063049', nome: 'Napoli' }],
    ['portici', { codiceIstat: '063059', nome: 'Portici' }]
]);
const municipi = { '063049': [14.25009, 40.84026], '063059': [14.3549, 40.82508] };

test('interni sul Banco, esterni sul municipio del loro comune, OPT nella propria sede', () => {
    const sedi = raggruppaSedi({
        candidati: [
            candidato('i1', 'INTERNO_BANCO', 'napoli'),
            candidato('i1', 'INTERNO_BANCO', 'napoli', 'CENTRO_PICUS_A_DISTANZA'),
            candidato('e1', 'ESTERNO_PAGATO_BANCO', 'napoli'),
            candidato('e2', 'ESTERNO_PAGATO_BANCO', '063049', 'COMUNE_LIMITROFO'),
            candidato('e3', 'ESTERNO_PAGATO_BANCO', '063059', 'COMUNE_LIMITROFO'),
            candidato('o1', 'OPT', 'napoli'),
            candidato('o2', 'OPT', '063059', 'COMUNE_LIMITROFO')
        ],
        posizioniOpt: new Map([['o1', { accountId: 'o1', indirizzo: 'Via Toledo 156', latitudine: 40.8413, longitudine: 14.2488, fotoVersione: 7 }]]),
        municipi,
        comune: chiave => comuni.get(chiave)
    });
    const perId = new Map(sedi.map(s => [s.id, s]));

    assert.deepEqual(perId.get('banco').lonLat, CENTRO_PICUS.lonLat);
    assert.equal(perId.get('banco').voci.length, 2, 'entrambi gli ambiti dell’operatore interno');
    assert.deepEqual(perId.get('municipio:napoli').voci.map(v => v.candidato.erogatore.accountId), ['e1', 'e2'],
        'codice di catalogo e codice ISTAT dello stesso comune finiscono sullo stesso municipio');
    assert.deepEqual(perId.get('municipio:napoli').lonLat, municipi['063049']);
    assert.equal(perId.get('municipio:portici').titolo, 'Municipio di Portici');
    assert.deepEqual(perId.get('opt:o1').lonLat, [14.2488, 40.8413]);
    assert.equal(perId.get('opt:o1').foto, '/api/erogatori/opt/o1/foto?v=7');
    assert.equal(perId.get('opt:o2').sedeIndicata, false);
    assert.deepEqual(perId.get('opt:o2').lonLat, municipi['063059'], 'senza sede l’OPT sta sul municipio del suo comune');
    assert.equal(perId.get('opt:o2').foto, '');
});

test('un esterno che lavora in più comuni vicini compare sul municipio di ognuno, con il comune della voce', () => {
    const suPiuComuni = candidato('e1', 'ESTERNO_PAGATO_BANCO', 'napoli');
    suPiuComuni.erogatore.altriComuni = ['portici', '063049'];
    const sedi = raggruppaSedi({ candidati: [suPiuComuni], municipi, comune: chiave => comuni.get(chiave) });
    const perId = new Map(sedi.map(s => [s.id, s]));

    assert.deepEqual([...perId.keys()], ['banco', 'municipio:napoli', 'municipio:portici'],
        'il codice ISTAT di Napoli non crea un secondo municipio');
    assert.deepEqual(perId.get('municipio:napoli').voci.map(v => [v.candidato.erogatore.accountId, v.comuneVoce]),
        [['e1', 'napoli']]);
    assert.deepEqual(perId.get('municipio:portici').voci.map(v => [v.candidato.erogatore.accountId, v.comuneVoce]),
        [['e1', 'portici']]);
    assert.equal(perId.get('banco').voci.length, 0);
});

test('il Banco compare anche senza operatori interni compatibili', () => {
    const [banco] = raggruppaSedi({ candidati: [candidato('o1', 'OPT', 'napoli')] });
    assert.equal(banco.tipo, 'banco');
    assert.equal(banco.voci.length, 0);
});

test('lo stato del gruppo privilegia un disponibile, poi un’attesa; esaurito solo se tutti hanno detto no', () => {
    const voce = esito => ({ ultimo: esito ? { esito } : null });
    assert.equal(statoGruppo([voce('NON_DISPONIBILE'), voce('DISPONIBILE')]), 'disponibile');
    assert.equal(statoGruppo([voce(null), voce('IN_ATTESA')]), 'attesa');
    assert.equal(statoGruppo([voce('NON_DISPONIBILE'), voce('NON_DISPONIBILE')]), 'esaurito');
    assert.equal(statoGruppo([voce('NON_DISPONIBILE'), voce(null)]), '');
    assert.equal(statoGruppo([]), '');
});

test('le icone sovrapposte si dispongono in cerchio, quelle lontane restano ferme', () => {
    const spostamenti = distanziaSovrapposti([{ x: 100, y: 100 }, { x: 102, y: 101 }, { x: 400, y: 400 }], 40);
    const [a, b, c] = spostamenti;
    assert.deepEqual(c, { dx: 0, dy: 0 });
    const pa = { x: 100 + a.dx, y: 100 + a.dy };
    const pb = { x: 102 + b.dx, y: 101 + b.dy };
    assert.ok(Math.hypot(pa.x - pb.x, pa.y - pb.y) >= 39.9, 'dopo lo spostamento non si toccano');
});

test('le posizioni di un blocco di OPT si chiedono in una sola richiesta', () => {
    assert.equal(urlPosizioniOpt(['a', 'b c']), '/api/erogatori/opt/posizioni?id=a&id=b%20c');
});

test('le sedi di molte OPT si leggono a blocchi corti, poche richieste alla volta, unite per identificativo', async () => {
    const ids = Array.from({ length: 205 }, (_, i) => '00000000-0000-4000-8000-' + String(i).padStart(12, '0'));
    const url = [];
    let aperte = 0;
    let massimoAperte = 0;
    const { posizioni, parziale } = await caricaPosizioniOpt([...ids, ids[0]], async indirizzo => {
        url.push(indirizzo);
        aperte++;
        massimoAperte = Math.max(massimoAperte, aperte);
        await prossimoGiro();
        aperte--;
        return new URLSearchParams(indirizzo.split('?')[1]).getAll('id').map(accountId => ({ accountId }));
    });
    assert.equal(parziale, false);
    assert.equal(posizioni.size, 205);
    assert.equal(url.length, Math.ceil(205 / OPT_PER_BLOCCO_POSIZIONI));
    assert.ok(url.every(u => u.length < 2048), 'ogni URL resta sotto i 2 KB');
    assert.ok(massimoAperte > 1, 'i blocchi si chiedono in parallelo');
    assert.ok(massimoAperte <= BLOCCHI_POSIZIONI_IN_PARALLELO, 'mai più richieste aperte del limite');
});

test('se un blocco di sedi non risponde si tengono gli altri e il dato è segnalato come parziale', async () => {
    const ids = Array.from({ length: 90 }, (_, i) => 'opt-' + i);
    const { posizioni, parziale } = await caricaPosizioniOpt(ids, async indirizzo => {
        const blocco = new URLSearchParams(indirizzo.split('?')[1]).getAll('id');
        if (blocco.includes('opt-50')) throw new Error('HTTP 400');
        return blocco.map(accountId => ({ accountId }));
    });
    assert.equal(parziale, true);
    assert.equal(posizioni.size, 90 - OPT_PER_BLOCCO_POSIZIONI);
    assert.ok(posizioni.has('opt-0'), 'il primo blocco resta');
    assert.ok(posizioni.has('opt-89'), 'l’ultimo blocco resta');
    assert.equal(posizioni.has('opt-50'), false, 'il blocco senza risposta manca');
});

test('senza OPT non parte nessuna richiesta di sedi', async () => {
    const risultato = await caricaPosizioniOpt([], () => assert.fail('nessuna richiesta attesa'));
    assert.deepEqual([...risultato.posizioni], []);
    assert.equal(risultato.parziale, false);
});
