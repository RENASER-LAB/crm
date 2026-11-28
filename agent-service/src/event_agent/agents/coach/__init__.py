"""El coach (spec 043): califica conversaciones (`calificar`) y propone cambios a la marca (`informe`)."""
from event_agent.agents.coach.calificar import build_calificar_graph
from event_agent.agents.coach.deps import CoachDeps
from event_agent.agents.coach.informe import build_informe_graph
from event_agent.agents.coach.prompts import CRITERIOS_DE_JUICIO

__all__ = ["CRITERIOS_DE_JUICIO", "CoachDeps", "build_calificar_graph", "build_informe_graph"]
