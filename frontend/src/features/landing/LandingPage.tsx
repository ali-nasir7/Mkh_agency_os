import { lazy, Suspense, useEffect } from 'react';
import { Link } from 'react-router';
import { motion } from 'framer-motion';
import { useAuth } from '@/lib/auth/AuthContext';
import { Doors, Faq, FinalCTA, FlowDemo, Footer, Marquee, Proof, WhosMKH } from './Sections';
import './landing.css';

/*
 * The MKH Portal landing page: the official entry point of MKH Agency OS ("/").
 * Ported from the owner's Next.js project (app/page.jsx + components/Nav.jsx). Markup, copy, class names, animation
 * timings and the 3D scene are unchanged. Differences: React Router instead of Next routing; the 3D scene is a lazy
 * chunk (like Next's dynamic(..., { ssr: false })); a signed-in visitor gets "Open your dashboard" instead of the
 * Growth Partner login button.
 */
const Scene3D = lazy(() => import('./Scene3D'));

const heroAnim = (d: number) => ({
  initial: { opacity: 0, y: 40 },
  animate: { opacity: 1, y: 0 },
  transition: { duration: 0.8, delay: d, ease: [0.22, 0.9, 0.3, 1] as [number, number, number, number] },
});

function Nav() {
  const { state } = useAuth();
  const signedIn = state.status === 'authenticated';
  return (
    <div className="pnav"><div className="wrap bar">
      <Link to="/"><img src="/brand/portal-logo-white.png" alt="MKH Digital Solution" width={104} height={40} style={{ height: 40, width: 'auto' }} /></Link>
      <div className="links">
        <a className="hidem" href="#whos">Who&apos;s MKH</a>
        <a className="hidem" href="#doors">The Portal</a>
        <a className="hidem" href="#flow">How It Works</a>
        <a className="hidem" href="#proof">Proof</a>
        {signedIn ? <Link className="btn sm" to="/app">Open your dashboard</Link> : <>
          <Link to="/login">Login</Link>
          <Link className="btn sm" to="/login?role=partner">Growth Partner Login</Link>
        </>}
      </div>
    </div></div>
  );
}

export function LandingPage() {
  useEffect(() => { document.title = 'MKH Portal - Your Growth. On One Screen.'; return () => { document.title = 'MKH Agency OS'; }; }, []);
  return (
    <div className="mkh-landing">
      <Nav />
      <header className="hero">
        <div className="gridbg" />
        <div className="wrap hero-grid">
          <div>
            <motion.div {...heroAnim(0.05)}><span className="kick">The MKH Portal - Not Another Login Page</span></motion.div>
            <motion.h1 {...heroAnim(0.15)}>Your Growth.<br /><span className="out">On One</span><br /><span className="r">Screen.</span></motion.h1>
            <motion.p className="lede" {...heroAnim(0.3)}>
              Proposals, approvals, projects, reports. The entire agency, live in your pocket.
              <b> No WhatsApp chaos. No &ldquo;sir, any update?&rdquo; energy.</b> Just the work, moving.
            </motion.p>
            <motion.div style={{ display: 'flex', gap: 12, flexWrap: 'wrap' }} {...heroAnim(0.45)}>
              <Link className="btn" to="/login?role=partner">Enter the Portal</Link>
              <a className="btn ghost" href="#whos">Who&apos;s MKH?</a>
            </motion.div>
            <motion.div className="chiprow" {...heroAnim(0.6)}>
              <span className="hchip"><b>Since</b> 2019</span>
              <span className="hchip"><b>6</b> markets, <b>1</b> team</span>
              <span className="hchip"><span className="rd">5-in-1</span> Growth System</span>
              <span className="hchip">ROAS <b>11.62</b> snapshot</span>
            </motion.div>
          </div>
          <motion.div className="scenebox" initial={{ opacity: 0, scale: 0.96 }} animate={{ opacity: 1, scale: 1 }} transition={{ duration: 1.1, delay: 0.35 }}>
            <Suspense fallback={null}><Scene3D /></Suspense>
          </motion.div>
        </div>
        <div className="scrolldown">The team is in session - scroll</div>
      </header>
      <Marquee />
      <WhosMKH />
      <Doors />
      <FlowDemo />
      <Proof />
      <Faq />
      <FinalCTA />
      <Footer />
    </div>
  );
}
