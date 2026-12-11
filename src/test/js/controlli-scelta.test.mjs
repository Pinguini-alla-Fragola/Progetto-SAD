/**
 * Menu e calendari di PICUS per tutta la pagina: i controlli che ci sono già e quelli che le sezioni aggiungono dopo.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { collegaControlliScelta } from '../../main/resources/static/js/controlli-scelta.js';
import { ElementoFinto, creaCampoData, creaDocumento, creaSelect } from './supporto/documento-componenti.mjs';

test('arricchisce menu e date della pagina e quelli aggiunti dopo, una volta sola per documento', () => {
    const documento = creaDocumento();
    let avvisa = null;
    // Anche i menu osservano il loro <select>: qui interessa solo chi osserva il body.
    documento.defaultView.MutationObserver = class {
        constructor(funzione) { this.funzione = funzione; }
        observe(nodo, opzioni) {
            if (nodo !== documento.body) return;
            assert.deepEqual(opzioni, { childList: true, subtree: true });
            avvisa = this.funzione;
        }
    };
    const select = creaSelect(documento, [['Tutti', ''], ['Aperte', 'A']]);
    const data = creaCampoData(documento);
    collegaControlliScelta(documento);
    collegaControlliScelta(documento);
    assert.equal(documento.body.querySelectorAll('.sel-campo').length, 1);
    assert.equal(documento.body.querySelectorAll('.data-campo').length, 1);
    assert.ok(select.classList.contains('sel-originale'));
    assert.ok(data.classList.contains('sel-originale'));

    const filtri = new ElementoFinto('div', documento);
    filtri.nodeType = 1;
    documento.body.append(filtri);
    const aggiunto = creaSelect(documento, [['Tutti', '']]);
    filtri.append(aggiunto.parentElement);
    avvisa([{ addedNodes: [filtri, { nodeType: 3 }] }]);
    assert.ok(aggiunto.classList.contains('sel-originale'), 'il filtro aggiunto dopo ha il menu di PICUS');
    assert.equal(documento.body.querySelectorAll('.sel-campo').length, 2);
});
