import { setupServer } from 'msw/node'
import { ganttHandlers } from './handlers/ganttHandlers'
import { milestoneHandlers } from './handlers/milestoneHandlers'
import { projectHandlers } from './handlers/projectHandlers'
import { projectHomeHandlers } from './handlers/projectHomeHandlers'
import { nasHandlers } from './handlers/nasHandlers'
import { issueHandlers } from './handlers/issueHandlers'
import { memberHandlers } from './handlers/memberHandlers'
import { collabHandlers } from './handlers/collabHandlers'
import { recordHandlers } from './handlers/recordHandlers'
import { budgetHandlers } from './handlers/budgetHandlers'
import { obligationHandlers } from './handlers/obligationHandlers'
import { evidenceHandlers } from './handlers/evidenceHandlers'
import { adminHandlers } from './handlers/adminHandlers'
import { docqaHandlers } from './handlers/docqaHandlers'
import { waHandlers } from './handlers/waHandlers'

export const server = setupServer(
  ...projectHandlers,
  ...projectHomeHandlers,
  ...ganttHandlers,
  ...milestoneHandlers,
  ...nasHandlers,
  ...issueHandlers,
  ...memberHandlers,
  ...collabHandlers,
  ...recordHandlers,
  ...budgetHandlers,
  ...obligationHandlers,
  ...evidenceHandlers,
  ...adminHandlers,
  ...docqaHandlers,
  ...waHandlers,
)
