import { Link } from 'react-router-dom'
import {
  Music2,
  PartyPopper,
  Images,
  Users,
  Trophy,
  Drama,
  Palette,
  Monitor,
  ArrowRight,
  ArrowUpRight,
  AudioLines,
  Search,
  TicketCheck,
  CalendarCheck,
} from 'lucide-react'
export const categories = [
  ['Concert', Music2],
  ['Festival', PartyPopper],
  ['Sports', Trophy],
  ['Theatre', Drama],
  ['Workshop', Palette],
  ['Conference', Monitor],
  ['Exhibition', Images],
  ['Networking', Users],
]
export function artwork(category) {
  const i = categories.findIndex(
    ([label]) => label.toLowerCase() === category.toLowerCase(),
  )
  const Icon = categories[i]?.[1] || TicketCheck
  return (
    <span className={'art tone' + (i + 1)}>
      <Icon />
    </span>
  )
}
export default function Home() {
  return (
    <>
      <section className="hero">
        <div className="wrap">
          <div className="eyebrow">
            <AudioLines /> Discover. Experience. Remember.
          </div>
          <h2>
            Find your next
            <br />
            <em>unforgettable</em>
            <br />
            experience.
          </h2>
          <p>
            From live music to hands-on workshops, discover events you love and
            book tickets in a few clicks.
          </p>
          <Link className="btn" to="/events">
            Explore events <ArrowRight />
          </Link>
        </div>
      </section>
      <section id="categories" className="wrap section">
        <div className="row">
          <h2>Explore by category</h2>
          <Link to="/events">
            View all events <ArrowRight />
          </Link>
        </div>
        <div className="categories">
          {categories.map(([name]) => (
            <Link key={name} to={'/events?category=' + name}>
              {artwork(name)}
              {name}
              <ArrowUpRight />
            </Link>
          ))}
        </div>
      </section>
      <section id="how">
        <div className="wrap section">
          <h2>How it works</h2>
          <div className="grid3">
            {[
              [
                Search,
                'Discover events',
                'Filter by venue, category, dates or price.',
              ],
              [
                TicketCheck,
                'Book your tickets',
                'Choose your seats by quantity and confirm your booking.',
              ],
              [
                CalendarCheck,
                'Manage your plans',
                'Find your tickets or cancel before the event starts.',
              ],
            ].map(([Icon, label, detail]) => (
              <article key={label}>
                <Icon />
                <h3>{label}</h3>
                <p>{detail}</p>
              </article>
            ))}
          </div>
        </div>
      </section>
    </>
  )
}
