package org.farmsuite.fhir.interceptors;

import ca.uhn.fhir.interceptor.api.Hook;
import ca.uhn.fhir.interceptor.api.Interceptor;
import ca.uhn.fhir.interceptor.api.Pointcut;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import ca.uhn.fhir.rest.api.server.SystemRequestDetails;
import ca.uhn.fhir.rest.server.exceptions.ForbiddenOperationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.farmsuite.fhir.config.FarmSuitePermission;
import org.farmsuite.fhir.config.PermissionAction;
import org.farmsuite.sso.session.UserSessionModel;
import org.farmsuite.sso.session.UserSessionRepository;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r5.model.Group;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Las plantillas de rol ({@code Group} con {@code membership = definitional}) deciden qué permisos tiene
 * cada usuario, así que escribirlas exige el permiso de la acción sobre {@code Permission}
 * ({@code Permission.c}, {@code .u} o {@code .d}, o el comodín {@code *}), no basta con el de {@code Group}.
 * Las reglas de {@code FarmSuiteRules} solo ven tipo e id, por eso se comprueba aquí con el cuerpo del recurso.
 *
 * <p>En una modificación cuenta el recurso viejo y el nuevo: convertir un {@code Group} en plantilla, o una
 * plantilla en {@code Group} normal, también exige {@code Permission.u}. Los {@code Group} que no son
 * plantilla, y leer o buscar, no cambian. La cuenta de servicio y las operaciones internas quedan exentas.
 * Registrar en {@code hapi.fhir.custom-interceptor-classes} (application.yaml y chart/values.yaml).
 */
@Slf4j
@Interceptor
@Component
@RequiredArgsConstructor
public class RoleTemplateWriteInterceptor {

	private static final String PERMISSION = "Permission";

	private final UserSessionRepository userSessionRepository;

	@Hook(Pointcut.STORAGE_PRESTORAGE_RESOURCE_CREATED)
	public void onCreated(IBaseResource theResource, RequestDetails theRequestDetails) {
		if (isRoleTemplate(theResource)) require(theRequestDetails, PermissionAction.CREATE, "crear");
	}

	@Hook(Pointcut.STORAGE_PRESTORAGE_RESOURCE_UPDATED)
	public void onUpdated(IBaseResource theOldResource, IBaseResource theNewResource, RequestDetails theRequestDetails) {
		if (isRoleTemplate(theOldResource) || isRoleTemplate(theNewResource)) {
			require(theRequestDetails, PermissionAction.UPDATE, "modificar");
		}
	}

	@Hook(Pointcut.STORAGE_PRESTORAGE_RESOURCE_DELETED)
	public void onDeleted(IBaseResource theResource, RequestDetails theRequestDetails) {
		if (isRoleTemplate(theResource)) require(theRequestDetails, PermissionAction.DELETE, "borrar");
	}

	static boolean isRoleTemplate(IBaseResource resource) {
		return resource instanceof Group group && group.getMembership() == Group.GroupMembershipBasis.DEFINITIONAL;
	}

	private void require(RequestDetails requestDetails, PermissionAction action, String verb) {
		if (requestDetails == null || requestDetails instanceof SystemRequestDetails || userSessionRepository.isAdmin()) return;
		List<String> permissions = userSessionRepository.getUserSession().map(UserSessionModel::getPermission).orElse(null);
		if (permissions != null && permissions.stream().anyMatch(raw -> grants(raw, action))) return;
		throw new ForbiddenOperationException("Para " + verb + " una plantilla de rol hace falta permiso sobre Permission");
	}

	private static boolean grants(String raw, PermissionAction action) {
		if (raw == null) return false;
		try {
			return FarmSuitePermission.parse(raw).grants(PERMISSION, action);
		} catch (IllegalArgumentException e) {
			log.debug("Permiso mal formado en el claim del token, se ignora: '{}'", raw);
			return false;
		}
	}
}
