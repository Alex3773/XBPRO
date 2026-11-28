import { useState } from 'react';

type Tab = 'schedule' | 'news' | 'profile';

const lessons = [
  { time: '08:30', end: '09:15', title: 'Математика', room: 'Кабинет 12', teacher: 'Ирина Викторовна' },
  { time: '09:25', end: '10:10', title: 'Русский язык', room: 'Кабинет 8', teacher: 'Елена Сергеевна' },
  { time: '10:25', end: '11:10', title: 'История', room: 'Кабинет 21', teacher: 'Андрей Петрович' },
  { time: '11:20', end: '12:05', title: 'Английский язык', room: 'Кабинет 15', teacher: 'Мария Ивановна' },
];

const dateLabel = new Intl.DateTimeFormat('ru-RU', {
  weekday: 'long',
  day: 'numeric',
  month: 'long',
}).format(new Date());

export default function App() {
  const [tab, setTab] = useState<Tab>('schedule');
  const [selectedDay, setSelectedDay] = useState<'Сегодня' | 'Завтра'>('Сегодня');

  return (
    <main className="app-shell">
      <header className="topbar">
        <div className="brand-mark" aria-hidden="true">ХБ</div>
        <div className="brand-copy">
          <span className="eyebrow">МИНИ-ПРИЛОЖЕНИЕ</span>
          <strong>ХБ Калинковичи</strong>
        </div>
        <span className="online-dot" title="Приложение готово" />
      </header>

      <section className="hero">
        <div className="hero-orb orb-one" />
        <div className="hero-orb orb-two" />
        <span className="eyebrow">ТВОЙ УЧЕБНЫЙ ДЕНЬ</span>
        <h1>Всё важное<br />под рукой<span>.</span></h1>
        <p>Расписание, новости и профиль — в одном месте.</p>
        <div className="hero-date">✦ &nbsp; {dateLabel}</div>
      </section>

      {tab === 'schedule' && (
        <section className="content-section" aria-labelledby="schedule-title">
          <div className="section-heading">
            <div>
              <span className="eyebrow">ПЛАН НА ДЕНЬ</span>
              <h2 id="schedule-title">Расписание</h2>
            </div>
            <span className="lesson-count">{lessons.length} урока</span>
          </div>
          <div className="day-switch" role="group" aria-label="Выбрать день">
            {(['Сегодня', 'Завтра'] as const).map((day) => (
              <button
                className={selectedDay === day ? 'day-button selected' : 'day-button'}
                key={day}
                onClick={() => setSelectedDay(day)}
                type="button"
              >
                {day}
              </button>
            ))}
          </div>
          <div className="lesson-list">
            {lessons.map((lesson, index) => (
              <article className="lesson-card" key={lesson.time}>
                <div className="lesson-time"><strong>{lesson.time}</strong><span>{lesson.end}</span></div>
                <div className="timeline" aria-hidden="true"><span /></div>
                <div className="lesson-info">
                  <span className="lesson-number">УРОК {index + 1}</span>
                  <h3>{lesson.title}</h3>
                  <p>{lesson.room} <span>·</span> {lesson.teacher}</p>
                </div>
              </article>
            ))}
          </div>
          <p className="demo-note">Демо-расписание — подключение данных можно настроить отдельно.</p>
        </section>
      )}

      {tab === 'news' && (
        <section className="content-section empty-state">
          <span className="empty-icon">✦</span><span className="eyebrow">БУДЬ В КУРСЕ</span><h2>Новости</h2>
          <p>Здесь появятся объявления и новости колледжа после подключения источника данных.</p>
        </section>
      )}

      {tab === 'profile' && (
        <section className="content-section empty-state">
          <span className="empty-icon">◎</span><span className="eyebrow">ТВОЙ АККАУНТ</span><h2>Профиль</h2>
          <p>Открой приложение в Telegram, чтобы продолжить настройку Mini App.</p>
        </section>
      )}

      <nav className="bottom-nav" aria-label="Главная навигация">
        <button className={tab === 'schedule' ? 'nav-item active' : 'nav-item'} onClick={() => setTab('schedule')} type="button"><span>▦</span><small>Расписание</small></button>
        <button className={tab === 'news' ? 'nav-item active' : 'nav-item'} onClick={() => setTab('news')} type="button"><span>◈</span><small>Новости</small></button>
        <button className={tab === 'profile' ? 'nav-item active' : 'nav-item'} onClick={() => setTab('profile')} type="button"><span>◎</span><small>Профиль</small></button>
      </nav>
    </main>
  );
}
