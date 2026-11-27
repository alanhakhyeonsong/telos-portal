import { QueryClientProvider } from '@tanstack/react-query'
import { lazy, Suspense, useState, type ComponentType } from 'react'
import { createBrowserRouter, Navigate, RouterProvider } from 'react-router'
import { ListSkeleton, ToastProvider, TooltipProvider } from '@/design/components'
import { AuthGate } from './AuthGate'
import { AppShell } from './AppShell'
import { NotFoundPage } from './NotFoundPage'
import { createQueryClient } from './queryClient'

/** 화면별로 나눠 받는다(첫 화면 크기를 줄인다) */
function page<K extends string>(load: () => Promise<Record<K, ComponentType>>, name: K) {
  const Component: ComponentType = lazy(() => load().then((m) => ({ default: m[name] as ComponentType })))
  return (
    <Suspense fallback={<ListSkeleton rows={4} />}>
      <Component />
    </Suspense>
  )
}

export const routes = [
  {
    element: <AuthGate />,
    children: [
      {
        element: <AppShell />,
        children: [
          { index: true, element: <Navigate to="/apps" replace /> },
          { path: 'apps', element: page(() => import('@/features/apps/AppListPage'), 'AppListPage') },
          { path: 'apps/:team/:app', element: page(() => import('@/features/apps/AppDetailPage'), 'AppDetailPage') },
          { path: 'apps/:team/:app/connection', element: page(() => import('@/features/connect/ConnectionPage'), 'ConnectionPage') },
          { path: 'teams/:team/members', element: page(() => import('@/features/members/MembersPage'), 'MembersPage') },
          { path: 'connect', element: page(() => import('@/features/connect/ConnectPage'), 'ConnectPage') },
          { path: 'platform', element: page(() => import('@/features/platform/PlatformPage'), 'PlatformPage') },
          { path: 'platform/tenants/new', element: page(() => import('@/features/platform/TenantRegistrationPage'), 'TenantRegistrationPage') },
          { path: 'platform/tenants/:tenant/registration', element: page(() => import('@/features/platform/RegistrationStatusPage'), 'RegistrationStatusPage') },
          { path: '*', element: <NotFoundPage /> },
        ],
      },
    ],
  },
]

export function App() {
  const [client] = useState(createQueryClient)
  const [router] = useState(() => createBrowserRouter(routes))
  return (
    <QueryClientProvider client={client}>
      <TooltipProvider>
        <ToastProvider>
          <RouterProvider router={router} />
        </ToastProvider>
      </TooltipProvider>
    </QueryClientProvider>
  )
}
