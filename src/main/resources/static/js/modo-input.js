// Caricato nella testata, prima dei moduli. Il contorno di fuoco serve a chi si sposta con la tastiera: dopo un tocco
// o un clic, anche quando la pagina sposta il fuoco da sola (una finestra che si apre, una sezione mostrata), il
// browser lo disegnerebbe comunque. Qui si ricorda l'ultimo modo usato in data-input sulla radice: «tastiera» dopo Tab
// o un tasto di spostamento fuori da un campo di testo, «puntatore» dopo un tocco o un clic. picus.css nasconde il
// contorno con «puntatore»; senza questo script la pagina lo mostra come sempre.
(() => {
    const radice = document.documentElement;
    const SPOSTAMENTI = new Set(['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight', 'Home', 'End', 'PageUp', 'PageDown']);
    const CAMPO_DI_TESTO = 'input:not([type="checkbox"], [type="radio"], [type="button"], [type="submit"], [type="reset"], '
        + '[type="range"]), textarea, select, [contenteditable]:not([contenteditable="false"])';

    const imposta = modo => {
        if (radice.dataset.input !== modo) radice.dataset.input = modo;
    };
    const spostamento = evento => evento.key === 'Tab'
        || (SPOSTAMENTI.has(evento.key) && !evento.target?.closest?.(CAMPO_DI_TESTO));

    imposta('puntatore');
    addEventListener('keydown', evento => {
        if (spostamento(evento)) imposta('tastiera');
    }, true);
    addEventListener('pointerdown', () => imposta('puntatore'), true);
})();
