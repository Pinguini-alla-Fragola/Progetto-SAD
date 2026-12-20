(() => {
    let idleTimer;

    function wake() {
        document.body.classList.remove('idle');
        clearTimeout(idleTimer);
        idleTimer = setTimeout(() => document.body.classList.add('idle'), 2600);
    }

    ['mousemove', 'mousedown', 'touchstart', 'keydown'].forEach(event => {
        document.addEventListener(event, wake, { passive: true });
    });
    wake();
})();
