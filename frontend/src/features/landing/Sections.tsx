import { useState } from 'react';
import { Link } from 'react-router';
import { motion, useReducedMotion } from 'framer-motion';

/*
 * Landing sections, ported from the owner's Next.js project (components/Sections.jsx). Copy, structure and class
 * names are unchanged; Next's Link/Image became React Router's Link and a plain img, and types were added.
 */

const fade = {
  initial: { opacity: 0, y: 34 },
  whileInView: { opacity: 1, y: 0 },
  viewport: { once: true, margin: '-70px' },
  transition: { duration: 0.65, ease: [0.22, 0.9, 0.3, 1] as [number, number, number, number] },
};

export function Marquee() {
  const items = 'NO VANITY METRICS \u2726 JUST NUMBERS \u2726 NO WHATSAPP CHAOS \u2726 ONE PORTAL \u2726 APPROVE. LOCK. LIVE. \u2726 ';
  return <div className="marquee"><div className="track">{items.repeat(4)}</div></div>;
}

export function WhosMKH() {
  const rows = [
    ['01', 'WE SELL OUTCOMES', 'Not posts. Not impressions. Leads, sales and growth, the only metrics invited to the meeting.'],
    ['02', 'ONE TEAM. ZERO HAND-OFFS.', 'The people who build your site run your ads and cut your videos. Nothing gets lost between freelancers.'],
    ['03', 'KARACHI TO THE WORLD', 'Founded 2019. Clients across Pakistan, the US, UK, Canada, Australia and Germany.'],
    ['04', 'STRAIGHT TALK ONLY', 'If it is not working, we say it first, with the fix and the date it ships.'],
    ['05', 'PROOF BEFORE CLAIMS', 'Dashboards over adjectives. If there is no number, it does not go in the deck.'],
  ];
  return (
    <section className="blk" id="whos"><div className="wrap">
      <motion.div {...fade}><div className="kick">The Question Everyone Asks</div><div className="rule" />
        <h2 className="big">Who&apos;s <span className="r">MKH?</span></h2></motion.div>
      <div className="mani">
        {rows.map(([n, t, d], i) => (
          <motion.div className="row" key={n} {...fade} transition={{ ...fade.transition, delay: i * 0.06 }}>
            <span className="no">{n}</span><span className="tx">{t}</span><span className="ds">{d}</span>
          </motion.div>
        ))}
      </div>
    </div></section>
  );
}

export function Doors() {
  const doors = [
    { role: 'employee', tag: 'The Team', title: 'Employee', text: 'Your tasks, your projects, your hours, your payslip. Open it in the morning, know exactly what winning today looks like.' },
    { role: 'partner', tag: 'The Clients', title: 'Growth Partner', text: 'Approve documents, watch projects move, read the weekly numbers. No chasing. No "sir, any update?" messages at 2 AM.' },
  ];
  return (
    <section className="blk" id="doors" style={{ paddingTop: 30 }}><div className="wrap">
      <motion.div {...fade}><div className="kick">The Portal</div><div className="rule" />
        <h2 className="big">One Login. <span className="out">Your Door.</span></h2>
        <p className="sub">This is not the agency website. This is the machine room. Pick your door and walk in.</p></motion.div>
      <div className="doors">
        {doors.map((d, i) => (
          <motion.div key={d.role} {...fade} transition={{ ...fade.transition, delay: i * 0.09 }}>
            <Link to={`/login?role=${d.role}`}><div className="door">
              <div className="tag">{d.tag}</div><h3>{d.title}</h3><p>{d.text}</p>
              <span className="go">Enter <span>&rarr;</span></span>
            </div></Link>
          </motion.div>
        ))}
      </div>
    </div></section>
  );
}

export function FlowDemo() {
  const [step, setStep] = useState(0);
  const steps = [
    ['01', 'APPROVE', 'The proposal lands in your portal. Read it, question it, approve it. One tap.'],
    ['02', 'PRICE LOCKED', 'The number freezes the second you approve. No surprises later, no scope creep theatre.'],
    ['03', 'PROJECT LIVE', 'The project starts itself. Tasks are created, the team is briefed, the clock starts.'],
  ];
  return (
    <section className="blk" id="flow" style={{ paddingTop: 30 }}><div className="wrap">
      <motion.div {...fade}><div className="kick">How It Works</div><div className="rule" />
        <h2 className="big">Approve. <span className="r">Lock.</span> Live.</h2>
        <p className="sub">The signature MKH move. Try it right here, this demo actually works:</p></motion.div>
      <motion.div className="flow" {...fade}>
        <div className="docbar">
          <div>
            <div style={{ fontWeight: 800, fontSize: 16.5 }}>Proposal + MOU - Website, CRM and Content System</div>
            <div style={{ color: '#8b8b93', fontSize: 13.5, marginTop: 4 }}>For a Growth Partner - $2,800 one-time + $1,000 / month</div>
            <div style={{ marginTop: 10 }}>
              {step === 0 && <span className="pill amber">AWAITING APPROVAL</span>}
              {step === 1 && <><span className="pill green">APPROVED</span> <span className="pill green">PRICE LOCKED</span></>}
              {step === 2 && <><span className="pill green">APPROVED</span> <span className="pill green">PRICE LOCKED</span> <span className="pill red">PROJECT LIVE</span></>}
            </div>
          </div>
          {step === 0 && <button className="btn" onClick={() => setStep(1)}>Approve &amp; Lock Price</button>}
          {step === 1 && <button className="btn" onClick={() => setStep(2)}>Start the Project</button>}
          {step === 2 && <button className="btn ghost" onClick={() => setStep(0)}>Replay</button>}
        </div>
        <div className="fsteps">
          {steps.map(([n, t, d], i) => (
            <div className={'fstep' + (step > i || (step === 2 && i === 2) ? ' done' : '')} key={n}>
              <div className="n">STEP {n} {step > i || (step === 2 && i === 2) ? '- DONE' : ''}</div><h4>{t}</h4><p>{d}</p>
            </div>
          ))}
        </div>
        {step === 2 && <p style={{ marginTop: 20, color: '#2fbf71', fontWeight: 700, fontSize: 15 }}>That is it. That is the whole onboarding. Welcome to being a Growth Partner.</p>}
      </motion.div>
    </div></section>
  );
}

export function Proof() {
  const stats = [
    { v: '1,247', k: 'Website Purchases', d: '+23.4% vs last period' },
    { v: '11.62', k: 'Purchase ROAS', d: '+32.7% - recent campaign snapshot' },
    { v: '40', sp: ' days', k: 'Full Build Programme', d: 'Website + CRM, start to live' },
    { v: '6', k: 'Markets Served', d: 'PK - US - UK - CA - AU - DE' },
  ];
  return (
    <section className="blk" id="proof" style={{ paddingTop: 30 }}><div className="wrap">
      <motion.div {...fade}><div className="kick">Proof, Not Promises</div><div className="rule" />
        <h2 className="big">Numbers Talk. <span className="out">We Listen.</span></h2></motion.div>
      <div className="proofgrid">
        {stats.map((s: { v: string; k: string; d: string; sp?: string }, i) => (
          <motion.div className="pstat" key={s.k} {...fade} transition={{ ...fade.transition, delay: i * 0.07 }}>
            <div className="v">{s.v}{s.sp && <span>{s.sp}</span>}</div><div className="k">{s.k}</div><div className="d">{s.d}</div>
          </motion.div>
        ))}
      </div>
    </div></section>
  );
}

export function Faq() {
  const qs = [
    ['How do I get an account?', 'You do not sign up. The MKH team creates your account when you become a Growth Partner or join the team, and your credentials land in your inbox. One less password to invent.'],
    ['What can a Growth Partner actually do here?', 'Approve proposals and MOUs (which locks the price and starts the project), track every project stage live, read weekly reports and message the team. Everything, basically.'],
    ['Is this the main MKH website?', 'No. The agency lives at mkhdigitalsolution.com. This portal lives on its own domain and exists for one reason: running the work.'],
    ['I am on the team. What is my door?', 'Employee login. Your tasks, projects, hours and payslips live there. Check in, tick tasks, go home on time.'],
  ];
  return (
    <section className="blk" style={{ paddingTop: 30 }}><div className="wrap">
      <motion.div {...fade}><div className="kick">Quick Answers</div><div className="rule" /><h2 className="big">Before You <span className="r">Ask</span></h2></motion.div>
      <div className="faq">
        {qs.map(([q, a]) => <motion.div className="q" key={q} {...fade}><b>{q}</b><p>{a}</p></motion.div>)}
      </div>
    </div></section>
  );
}

export function FinalCTA() {
  return (
    <div className="finalcta"><div className="wrap">
      <motion.div {...fade}>
        <h2>Stop Chasing Updates.</h2>
        <p style={{ margin: '18px auto 30px', maxWidth: 520, lineHeight: 1.7, color: '#ffd9da' }}>Your growth is already being built. Come watch it happen, live, from the inside.</p>
        <Link className="btn dark" to="/login?role=partner">Enter the Portal</Link>
      </motion.div>
    </div></div>
  );
}

export function Footer() {
  return (
    <footer><div className="wrap">
      <div style={{ display: 'flex', justifyContent: 'space-between', gap: 40, flexWrap: 'wrap' }}>
        <div style={{ maxWidth: 330 }}>
          <img src="/brand/portal-logo-white.png" alt="MKH" width={104} height={40} style={{ height: 38, width: 'auto' }} />
          <p style={{ marginTop: 14, fontSize: 14, lineHeight: 1.7 }}>MKH Digital Solution Private Limited. The growth agency from Karachi, working worldwide since 2019. This portal is the machine room.</p>
        </div>
        <div><b style={{ color: '#fff' }}>Doors</b><p style={{ marginTop: 10, fontSize: 14, lineHeight: 2.1 }}>
          <Link to="/login?role=employee">Employee Login</Link><br /><Link to="/login?role=partner">Growth Partner Login</Link></p></div>
        <div><b style={{ color: '#fff' }}>The Agency</b><p style={{ marginTop: 10, fontSize: 14, lineHeight: 2.1 }}>mkhdigitalsolution.com<br />Karachi, Pakistan<br />Working worldwide</p></div>
      </div>
      <Attribution />
      <div className="fbot"><span>Confidential and proprietary</span><span>&copy; 2026 MKH Digital Solution Private Limited</span></div>
    </div></footer>
  );
}

const PORTFOLIO = 'https://alis-portfolio-eight.vercel.app/';
const EASE = [0.22, 0.9, 0.3, 1] as [number, number, number, number];

/** Engineering credit: who builds and maintains the platform. Editorial, quiet, and motion-free when the visitor asks for less motion. */
export function Attribution() {
  const reduce = useReducedMotion();
  const line = (i: number) => (reduce ? {} : {
    initial: { y: '105%' }, whileInView: { y: '0%' }, viewport: { once: true, margin: '-40px' },
    transition: { duration: 0.9, delay: 0.08 + i * 0.12, ease: EASE },
  });
  const rise = (d: number) => (reduce ? {} : {
    initial: { opacity: 0, y: 12 }, whileInView: { opacity: 1, y: 0 }, viewport: { once: true, margin: '-40px' },
    transition: { duration: 0.8, delay: d, ease: EASE },
  });
  return (
    <section className="credit" aria-labelledby="credit-title">
      <motion.div className="credit-rule" aria-hidden="true" {...(reduce ? {} : {
        initial: { scaleX: 0 }, whileInView: { scaleX: 1 }, viewport: { once: true, margin: '-40px' }, transition: { duration: 1.1, ease: EASE },
      })} />
      <div className="credit-grid">
        <motion.p className="credit-kick" {...rise(0)}>Platform engineering</motion.p>
        <div>
          <h2 id="credit-title" className="credit-title">
            <span className="credit-mask"><motion.span className="credit-line" {...line(0)}>Engineered with intent.</motion.span></span>
            <span className="credit-mask"><motion.span className="credit-line dim" {...line(1)}>Built for what&rsquo;s next.</motion.span></span>
          </h2>
          <motion.p className="credit-body" {...rise(0.35)}>
            The internal platforms and digital systems powering MKH are engineered and maintained by{' '}
            <a className="credit-link" href={PORTFOLIO} target="_blank" rel="noopener noreferrer" aria-label="Ali Nasir (portfolio, opens in a new tab)">
              <span className="credit-name">Ali Nasir</span>
              <svg className="credit-arrow" viewBox="0 0 12 12" width="11" height="11" aria-hidden="true" focusable="false">
                <path d="M3 9 9 3M4.5 3H9v4.5" fill="none" stroke="currentColor" strokeWidth="1.4" strokeLinecap="round" strokeLinejoin="round" />
              </svg>
            </a>.
          </motion.p>
        </div>
      </div>
    </section>
  );
}
