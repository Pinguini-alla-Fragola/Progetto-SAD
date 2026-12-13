/**
 * Il server finto dell'area disponibilità (supporto/area-disponibilita.mjs) risponde come le API reali: i test che lo
 * usano per provare conteggi e letture fuori ordine si fidano di queste due proprietà.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { rispostaInSospeso } from './supporto/ambiente.mjs';
import { dettaglio, serverFinto } from './supporto/area-disponibilita.mjs';

const leggi = async ids => (await fetch('/api/contatti-disponibilita?ids=' + ids)).json();

test('la lettura in blocco restituisce ogni contatto una volta e registra gli id come li ha inviati la pagina', async t => {
    const server = serverFinto(t, { avvisi: [], contatti: [dettaglio('c1', 'IN_ATTESA'), dettaglio('c2', 'IN_ATTESA')] });

    const letti = await leggi('c2,c1,c2,c1');

    assert.deepEqual(letti.map(({ contatto }) => contatto.id), ['c2', 'c1'], 'senza ripetizioni, nell\'ordine richiesto');
    assert.deepEqual(server.letture, [['c2', 'c1', 'c2', 'c1']]);
});

test('una lettura trattenuta porta i dati letti alla partenza, anche se il contatto cambia durante l\'attesa', async t => {
    const { risposta: trattenuta, consegna } = rispostaInSospeso();
    const contatto = dettaglio('c1', 'IN_ATTESA');
    serverFinto(t, { avvisi: [], contatti: [contatto], attendi: () => trattenuta });

    const lettura = leggi('c1');
    contatto.contatto.esito = 'DISPONIBILE';
    contatto.rispondibile = false;
    consegna();

    const [letto] = await lettura;
    assert.equal(letto.contatto.esito, 'IN_ATTESA');
    assert.equal(letto.rispondibile, true);
});
