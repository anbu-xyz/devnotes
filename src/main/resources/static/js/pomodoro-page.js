(function () {
    const data = document.querySelector('.main').dataset;
    const actions = {
        'toggle': () => pomodoro.toggleTimer(),
        'choose': () => pomodoro.chooseTime(),
        'add-five': () => pomodoro.addFive(),
        'close': () => pomodoro.closeModal()
    };
    // the dialog comes after this script
    document.addEventListener('click', event => {
        const button = event.target.closest('[data-action]');
        if (button) actions[button.dataset.action]();
    });
    pomodoro.init({
        minutes: Number(data.minutes),
        seconds: Number(data.seconds),
        state: data.state,
        timeLeftInSeconds: Number(data.timeLeftInSeconds),
        updateTimestamp: data.updateTimestamp
    });
})();
