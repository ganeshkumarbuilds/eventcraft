import { useState } from 'react'
import { Link, useLocation, useNavigate, Navigate } from 'react-router-dom'
import { Eye, EyeOff, ArrowRight } from 'lucide-react'
import { useSession } from './Session'
import { Field, useAction, ErrorNote } from './common'
function Secret({ confirm, register }) {
  const [shown, set] = useState(false)
  const label = confirm ? 'Confirm password' : 'Password'
  return (
    <div className="secret">
      <Field
        label={label}
        type={shown ? 'text' : 'password'}
        name={confirm ? 'confirmation' : 'password'}
        required
        autoComplete={register ? 'new-password' : 'current-password'}
      />
      <button
        type="button"
        className="icon"
        aria-label={(shown ? 'Hide ' : 'Show ') + label.toLowerCase()}
        onClick={() => set(!shown)}
      >
        {shown ? <EyeOff /> : <Eye />}
      </button>
    </div>
  )
}
export default function Account({ register = false }) {
  const { client, signIn, user, expired } = useSession()
  const { run, busy, error, fail } = useAction()
  const [signingIn, setSigningIn] = useState(false)
  const { state } = useLocation(),
    navigate = useNavigate()
  if (user && signingIn)
    return <Navigate to="/events" state={{ welcome: true }} replace />
  if (user)
    return (
      <Navigate
        to={state?.from || (user.role === 'ADMIN' ? '/admin' : '/events')}
        replace
      />
    )
  function submit(e) {
    e.preventDefault()
    const fields = new FormData(e.currentTarget)
    const password = fields.get('password'),
      email = fields.get('email').trim(),
      name = fields.get('name')?.trim()
    if (register) {
      if (!name) return fail('Enter your name.')
      if (
        !password.trim() ||
        [...password].length < 12 ||
        new TextEncoder().encode(password).length > 72
      )
        return fail('Use at least 12 characters and at most 72 UTF-8 bytes.')
      if (password !== fields.get('confirmation'))
        return fail('Passwords do not match.')
    }
    run(async () => {
      if (register) {
        await client.register({ name, email, password })
        setSigningIn(true)
      }
      try {
        const result = await client.login({ email, password })
        if (!result?.accessToken || !result.user || !(result.expiresIn > 0))
          throw new Error('Unable to sign in. Please try again.')
        signIn(result)
      } catch (error) {
        if (!register) throw error
        navigate('/login', {
          state: { from: state?.from, created: true },
          replace: true,
        })
      }
    })
  }
  return (
    <section className="account">
      <form className="panel stack" onSubmit={submit}>
        <h1>{register ? 'Create account' : 'Welcome back'}</h1>
        <p>
          {register
            ? 'Join EventCraft to book your first experience.'
            : 'Log in to discover events and manage tickets.'}
        </p>
        {!register && state?.created && (
          <p role="status">Account created. Log in to continue.</p>
        )}
        {expired && <p>Your session expired. Please log in again.</p>}
        {register && (
          <Field
            label="Name"
            name="name"
            autoComplete="name"
            required
            maxLength={100}
          />
        )}
        <Field
          label="Email"
          name="email"
          type="email"
          autoComplete="email"
          required
          maxLength={254}
        />
        <Secret register={register} />
        {register && (
          <>
            <small>At least 12 characters, up to 72 UTF-8 bytes.</small>
            <Secret confirm register />
          </>
        )}
        <ErrorNote message={error} />
        {busy && (
          <small role="status">After inactivity, the server may take a minute to start.</small>
        )}
        <button disabled={busy || signingIn}>
          {signingIn ? 'Signing in…' : busy ? 'Please wait…' : register ? 'Create account' : 'Log in'}{' '}
          <ArrowRight />
        </button>
        <p>
          {register ? 'Already registered?' : 'New to EventCraft?'}{' '}
          <Link
            state={{ from: state?.from }}
            to={register ? '/login' : '/register'}
          >
            {register ? 'Log in' : 'Sign up'}
          </Link>
        </p>
      </form>
    </section>
  )
}
