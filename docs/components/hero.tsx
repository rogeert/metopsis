import Link from 'next/link';
import { appDescription, appName, appVersion } from '@/lib/shared';
import { Logo } from './logo';

const badges = [
  ['java', '25+'],
  ['ffmpeg', '6.1+'],
  ['version', appVersion],
] as const;

const links = [
  ['Basic usage', '/basic-usage'],
  ['Jobs', '/jobs'],
  ['HLS', '/streaming'],
  ['More examples', '/more-examples'],
] as const;

export function Hero() {
  return (
    <div className="flex flex-col items-center text-center">
      <Link
        href="/spring-boot"
        className="mb-8 inline-flex items-center gap-2 rounded-full border py-1 ps-1.5 pe-3 text-sm hover:bg-fd-accent"
      >
        <span className="rounded-full bg-brand px-2 text-[0.6875rem] font-bold tracking-wide text-white">NEW</span>
        Spring Boot starter
        <span aria-hidden>→</span>
      </Link>
      <div className="py-2">
        <Logo width={200} />
      </div>
      <h1 className="mt-5 mb-7 w-full border-b py-3 text-3xl font-bold">{appName}</h1>
      <p>{appDescription}</p>
      <ul className="my-6 flex flex-wrap justify-center gap-1.5 text-[0.71875rem] leading-5 font-medium text-white">
        {badges.map(([name, value]) => (
          <li key={name} className="flex overflow-hidden rounded-sm">
            <span className="bg-neutral-600 px-1.5">{name}</span>
            <span className="bg-brand px-1.5">{value}</span>
          </li>
        ))}
      </ul>
      <p className="flex flex-wrap justify-center gap-x-5 gap-y-1">
        {links.map(([title, href]) => (
          <Link key={href} href={href} className="hero-link">
            {title}
          </Link>
        ))}
      </p>
      <p className="mt-14 mb-8 text-fd-muted-foreground">Metopsis 0.1 is a preview: its API can still change.</p>
    </div>
  );
}
