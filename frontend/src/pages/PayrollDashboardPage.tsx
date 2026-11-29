import { Link } from 'react-router-dom'
import EmployeeWorkspaceLayout from '../components/EmployeeWorkspaceLayout'
import { AttendancePanel } from '../components/AttendanceUi'

export default function PayrollDashboardPage() {
  return (
    <EmployeeWorkspaceLayout
      title="Payroll overview"
      subtitle="Review salary configurations, calculate a monthly preview, and finalize locked payroll periods."
      eyebrow="PAYROLL MANAGEMENT"
    >
      <div className="attendance-page-grid">
        <AttendancePanel
          title="Payroll workflow"
          description="Payroll uses attendance results and organization-owned salary configurations. No country-specific tax or statutory rules are applied."
        >
          <div className="attendance-link-grid">
            <Link to="/organization/payroll/configurations">
              Manage salary configurations
            </Link>
            <Link to="/organization/payroll/periods">
              Preview and finalize a period
            </Link>
            <Link to="/organization/payroll/history">
              View payroll history and payslips
            </Link>
          </div>
        </AttendancePanel>

        <AttendancePanel
          title="Payment marker"
          description="A PAID status records that your organization paid payroll outside SalaryAI. The system does not send bank transfers or prove payment."
        >
          <p className="payroll-note">
            Finalization requires attendance to be payroll locked through the
            end of the month. Salary configurations must cover the full period.
          </p>
        </AttendancePanel>
      </div>
    </EmployeeWorkspaceLayout>
  )
}
