import { useEffect, useState } from 'react'
import { directoryClient } from '../../api/directory.js'
import { permissionLabels } from '../../format/permissionLabels.js'
import { Button } from '../../components/ui/Button.jsx'
import { PageHeader } from '../../components/ui/PageHeader.jsx'
import { LoadingState } from '../../components/ui/LoadingState.jsx'
import { Card } from '../../components/ui/Card.jsx'

export function PermissionDirectoryPage({ permissions = [], client = directoryClient }) {
  const allowed = ['ROLE_READ', 'PERMISSION_READ'].every(code => permissions.includes(code))
  return allowed ? <Directory client={client} /> : <p role="alert">Bạn không có quyền xem vai trò và phân quyền.</p>
}
function Directory({ client }) {
  const [state, setState] = useState({ loading: true })
  const [retry, setRetry] = useState(0)
  useEffect(() => {
    const controller = new AbortController(); setState({ loading: true })
    client.read({ signal: controller.signal }).then(data => { if (!controller.signal.aborted) setState({ data }) })
      .catch(error => { if (!controller.signal.aborted) setState({ error }) })
    return () => controller.abort()
  }, [client, retry])
  return <section className="category-page">
    <PageHeader title="Vai trò & phân quyền" description="Policy V1 và grants thực tế từ server. Chỉ xem; không chỉnh vai trò hoặc cấp quyền tại đây." />
    {state.loading && <LoadingState label="Đang tải phân quyền…" />}
    {state.error && <div role="alert">{state.error.status === 403 ? 'Không có quyền xem phân quyền.' : 'Không tải được phân quyền.'} <Button onClick={() => setRetry(x => x + 1)}>Thử lại</Button></div>}
    {state.data && <Card>
      {state.data.uncataloguedCodes.length > 0 && <p role="alert">Có mã runtime ngoài catalog; cần kiểm tra rollout.</p>}
      <div className="category-table-region" role="region" tabIndex={0} aria-label="Ma trận phân quyền">
        <table className="category-table"><thead><tr><th scope="col">Chức năng</th><th scope="col">Policy / runtime</th>
          {state.data.roles.map(role => <th scope="col" key={role.code}>{role.name}<br /><small>{role.code}</small></th>)}</tr></thead>
          <tbody>{state.data.items.map(item => <tr key={item.code}>
            <th scope="row">{permissionLabels[item.code] ?? item.code}<br /><small>{item.code}</small></th>
            <td>{item.policyStatus === 'APPROVED' ? 'Đã duyệt' : 'Không cấp trong V1'}<br /><small>{item.registered ? 'Đã đăng ký runtime' : 'Chưa đăng ký runtime'}</small></td>
            {state.data.roles.map(role => <td key={role.code} aria-label={`${item.code} ${role.code}`}>{item.grantedRoles.includes(role.code) ? 'Có grant' : '—'}</td>)}
          </tr>)}</tbody></table>
      </div>
    </Card>}
  </section>
}
