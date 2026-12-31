@import uk.anbu.devnotes.service.PomodoroService.PomodoroConfig
@import uk.anbu.devnotes.service.PomodoroService.PomodoroState
@param PomodoroConfig pomodoroConfig

<!DOCTYPE html>
<html lang="en">

<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Pomodoro ${pomodoroConfig.timeLeftInSeconds() / 60}:${pomodoroConfig.timeLeftInSeconds() % 60}</title>
    <link rel="stylesheet" href="/generated/css/font-awesome.min.css">
    <link rel="stylesheet" type="text/css" href="/css/style.css">
    <link rel="stylesheet" href="/css/pomodoro.css">
</head>

<body>
<div class="main"
     data-minutes="${pomodoroConfig.timeLeftInSeconds() / 60}"
     data-seconds="${pomodoroConfig.timeLeftInSeconds() % 60}"
     data-state="${String.valueOf(pomodoroConfig.state())}"
     data-time-left-in-seconds="${pomodoroConfig.timeLeftInSeconds()}"
     data-update-timestamp="${String.valueOf(pomodoroConfig.updateTimestamp())}">
    <div class="timer-circle" id="timer">${String.format("%02d:%02d", pomodoroConfig.timeLeftInSeconds() / 60, pomodoroConfig.timeLeftInSeconds() % 60)}</div>
    <div class="control-buttons">
        <button data-action="toggle" id="pauseResumeButton" class="btn-blue-glow">
            <i class="fas ${pomodoroConfig.state() == PomodoroState.RUNNING ? "fa-pause" : "fa-play"}"
               id="pauseResumeIcon"></i>
            <span id="pauseResumeText">${pomodoroConfig.state() == PomodoroState.RUNNING ? "Pause" : "Resume"}</span>
        </button>
        <button data-action="choose" id="chooseTimeButton" class="btn-blue-glow">
            <i class="fas fa-clock"></i>Choose Time
        </button>
    </div>
</div>
<script src="/js/pomodoro.js"></script>
<script src="/js/pomodoro-page.js"></script>
<div id="timerCompleteModal" class="modal">
    <div class="modal-content">
        <h2>Time's Up!</h2>
        <p>Your pomodoro session is complete.</p>
        <button data-action="add-five" class="btn-blue-glow">
            <i class="fas fa-plus-circle"></i>Add five minutes
        </button>
        <button data-action="close" class="btn-blue-glow">
            <i class="fas fa-times"></i>Close
        </button>
    </div>
</div>

</body>

</html>