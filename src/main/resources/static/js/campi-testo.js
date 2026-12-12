/** Con data-caratteri-unicode il maxlength della pagina si toglie: il campo si ritrova per l'attributo. */
const SELETTORE_CAMPI = 'textarea, input[type="text"][maxlength][data-character-count], '
    + 'input[type="text"][data-caratteri-unicode][data-character-count]';
const formatoNumero = new Intl.NumberFormat('it-IT');
const aggiornamenti = new WeakMap();
/**
 * Limiti dei campi con data-caratteri-unicode, contati in caratteri Unicode come li conta il server: un'emoji o una
 * lettera come 𐐀 valgono uno, mentre per maxlength valgono due unità UTF-16. Il maxlength della pagina resta il limite
 * senza script; con lo script lo sostituisce questo.
 */
const limitiUnicode = new WeakMap();
const larghezze = new WeakMap();
const documentiCollegati = new WeakSet();
let prossimoId = 0;

function ridimensiona(campo) {
    if (!campo.offsetWidth) return;
    const posizione = campo.scrollTop;
    campo.style.height = 'auto';
    campo.style.overflowY = 'hidden';
    const bordo = campo.offsetHeight - campo.clientHeight;
    const massimo = Number.parseFloat(window.getComputedStyle(campo).maxHeight) || Infinity;
    campo.style.height = `${Math.min(campo.scrollHeight + bordo, massimo)}px`;
    campo.style.overflowY = '';
    campo.scrollTop = posizione;
}

function contaCaratteri(campo, valore = campo.value) {
    return limitiUnicode.has(campo) ? Array.from(valore).length : valore.length;
}

/**
 * Misura un valore che si vuole scrivere nel campo rispetto al suo limite, contato come lo conta il campo: caratteri
 * Unicode con data-caratteri-unicode, unità UTF-16 con il solo maxlength. Serve a chi cambia il testo per conto di chi
 * scrive (la barra di formattazione), per non lasciare che il limite tagli a metà la modifica.
 *
 * @returns {{massimo: number, oltre: number}} il limite (Infinity se non c'è) e di quanti caratteri lo supera il valore
 */
export function misuraLimite(campo, valore) {
    const massimo = limitiUnicode.get(campo) ?? (campo.maxLength >= 0 ? campo.maxLength : Infinity);
    return { massimo, oltre: Math.max(0, contaCaratteri(campo, valore) - massimo) };
}

/**
 * Toglie l'eccedenza appena prima del cursore, cioè da quello che si è appena scritto o incollato, come fa maxlength,
 * senza spezzare un carattere.
 */
function rispettaLimite(campo, massimo) {
    const caratteri = Array.from(campo.value);
    const eccesso = caratteri.length - massimo;
    if (eccesso <= 0) return;
    const cursore = campo.selectionEnd ?? campo.value.length;
    const prima = Array.from(campo.value.slice(0, cursore));
    if (eccesso > prima.length) {
        campo.value = caratteri.slice(0, massimo).join('');
        return;
    }
    const testa = prima.slice(0, prima.length - eccesso).join('');
    campo.value = testa + campo.value.slice(cursore);
    campo.setSelectionRange?.(testa.length, testa.length);
}

function creaContatore(campo, massimo) {
    const soglia = Math.min(100, Math.ceil(massimo / 10));
    const contatore = document.createElement('span');
    contatore.className = 'character-count';
    contatore.setAttribute('aria-hidden', 'true');
    campo.insertAdjacentElement('afterend', contatore);

    const descrizione = document.createElement('span');
    descrizione.id = `picus-character-limit-${++prossimoId}`;
    descrizione.className = 'sr-only';
    descrizione.textContent = `Massimo ${formatoNumero.format(massimo)} ${massimo === 1 ? 'carattere' : 'caratteri'}.`;
    const ancoraggio = campo.closest('label') ?? campo;
    ancoraggio.insertAdjacentElement('afterend', descrizione);
    campo.setAttribute('aria-describedby', [campo.getAttribute('aria-describedby'), descrizione.id].filter(Boolean).join(' '));

    const annuncio = document.createElement('span');
    annuncio.className = 'sr-only';
    annuncio.setAttribute('aria-live', 'polite');
    annuncio.setAttribute('aria-atomic', 'true');
    ancoraggio.insertAdjacentElement('afterend', annuncio);
    let attesa;

    return (duranteScrittura) => {
        const residuo = massimo - contaCaratteri(campo);
        const numero = formatoNumero.format(Math.abs(residuo));
        const unita = Math.abs(residuo) === 1 ? 'carattere' : 'caratteri';
        const stato = residuo < 0 ? 'oltre il limite' : (residuo === 1 ? 'disponibile' : 'disponibili');
        const testo = `${numero} ${unita} ${stato}`;
        contatore.textContent = testo;
        contatore.dataset.limit = residuo < 0 ? 'over' : (residuo <= soglia ? 'near' : '');

        clearTimeout(attesa);
        if (duranteScrittura && residuo <= soglia) {
            attesa = setTimeout(() => { annuncio.textContent = testo; }, 600);
        } else {
            annuncio.textContent = '';
        }
    };
}

function prepara(campo, osservaMisure) {
    const area = campo.tagName === 'TEXTAREA';
    if (!aggiornamenti.has(campo)) {
        if ('caratteriUnicode' in (campo.dataset ?? {}) && campo.maxLength >= 0) {
            limitiUnicode.set(campo, campo.maxLength);
            campo.removeAttribute('maxlength');
        }
        const massimo = limitiUnicode.get(campo) ?? campo.maxLength;
        const contatore = massimo >= 0 ? creaContatore(campo, massimo) : null;
        const aggiorna = (duranteScrittura = false) => {
            contatore?.(duranteScrittura);
            if (area) ridimensiona(campo);
        };
        campo.addEventListener('input', evento => {
            // Durante la composizione di un testo il valore non è ancora definitivo: si controlla alla fine.
            if (!evento.isComposing && limitiUnicode.has(campo)) rispettaLimite(campo, massimo);
            aggiorna(!evento.isComposing);
        });
        aggiornamenti.set(campo, aggiorna);
    }
    aggiornamenti.get(campo)();
    if (area) osservaMisure.observe(campo);
}

function visitaCampi(nodo, azione) {
    if (nodo.matches?.(SELETTORE_CAMPI)) azione(nodo);
    nodo.querySelectorAll?.(SELETTORE_CAMPI).forEach(azione);
}

/**
 * Contatore dei caratteri e altezza che segue il testo per i campi della pagina, anche per quelli aggiunti dopo.
 * Si collega una volta per documento.
 */
export function collegaCampiTesto(documento = document) {
    if (documentiCollegati.has(documento)) return;
    documentiCollegati.add(documento);
    const osservaMisure = new ResizeObserver(voci => {
        for (const { target } of voci) {
            if (larghezze.get(target) === target.offsetWidth) continue;
            larghezze.set(target, target.offsetWidth);
            ridimensiona(target);
        }
    });
    const preparaCampo = campo => prepara(campo, osservaMisure);

    visitaCampi(documento, preparaCampo);
    new MutationObserver(movimenti => {
        for (const { addedNodes, removedNodes } of movimenti) {
            for (const nodo of removedNodes) {
                visitaCampi(nodo, campo => {
                    if (campo.tagName === 'TEXTAREA' && !campo.isConnected) osservaMisure.unobserve(campo);
                });
            }
            for (const nodo of addedNodes) visitaCampi(nodo, preparaCampo);
        }
    }).observe(documento.body, { childList: true, subtree: true });

    documento.addEventListener('reset', evento => {
        setTimeout(() => {
            if (!evento.defaultPrevented) visitaCampi(evento.target, campo => aggiornamenti.get(campo)?.());
        }, 0);
    });

    window.addEventListener('pageshow', () => visitaCampi(documento, campo => aggiornamenti.get(campo)?.()));
}
