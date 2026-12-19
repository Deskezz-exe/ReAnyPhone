// Things an agent made in ReAnyPhone on a tablet. Files live in ../demos/.
// Each entry: { type: 'video' | 'iframe' | 'image', src, poster?, tall?, open?,
//               title: { en, ru }, text: { en, ru }, prompt?: { en, ru } }
export const MADE = [
  {
    type: 'video',
    src: 'demos/video/late-80ms.mp4',
    poster: 'demos/video/late-80ms.jpg',
    tall: true,
    title: {
      en: 'Short video: "You are 80 milliseconds late"',
      ru: 'Короткое видео «Ты опаздываешь на 80 миллисекунд»',
    },
    text: {
      en: 'A 30-second vertical video in Russian: six animated scenes, original typography, music and sound effects synthesized by the agent, rendered to MP4 right on the tablet with HyperFrames.',
      ru: 'Вертикальный ролик на 30 секунд: шесть анимированных сцен, своя типографика, музыка и звуки, которые агент синтезировал сам. Отрендерен в MP4 прямо на планшете через HyperFrames.',
    },
  },
  {
    type: 'iframe',
    src: 'demos/landing/index.html',
    open: 'demos/landing/index.html',
    tall: true,
    title: {
      en: 'Website: a landing page for a field recorder',
      ru: 'Сайт: лендинг полевого рекордера',
    },
    text: {
      en: 'A one-page site in Russian for a made-up sound app, with a working four-layer mixer that plays sound right in the browser. No frameworks or outside files: fonts, icons and sound are all inside.',
      ru: 'Одностраничный сайт выдуманного приложения для записи звука, с рабочим пультом на четыре слоя: звук играет прямо в браузере. Без фреймворков и внешних файлов: шрифты, иконки и звук внутри.',
    },
  },
  {
    type: 'iframe',
    src: 'demos/game/index.html',
    open: 'demos/game/index.html',
    tall: true,
    title: {
      en: 'Game: "Firefly"',
      ru: 'Игра «Светлячок»',
    },
    text: {
      en: 'A small night game in Russian, played with one finger: lead a firefly to the pollen and away from the rain. Sound, a best score and pause are there. One HTML file, nothing else.',
      ru: 'Маленькая ночная игра в одно касание: веди светлячка к пыльце и уходи от дождя. Есть звук, рекорд и пауза. Один HTML-файл, больше ничего.',
    },
  },
];
