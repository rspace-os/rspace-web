
<%@ include file="/common/taglibs.jsp"%>
<%-- A simple error format for returning from an Ajax call.--%>
<div id="ajaxError">
	<%-- Only a logged exception has a reference; a rejected request was not logged --%>
	<c:if test="${not empty errorId}">
		<spring:message code="errors.ajaxFragment.notice"/> <br />
		<p />
	</c:if>
	<%-- EscapeXmlELResolver escapes every String an EL expression resolves,
	     so c:out here would escape it a second time --%>
	<span id="ajaxErrorMsg">${exceptionMessage}</span>
	<c:if test="${not empty errorId}">
		<p id="ajaxErrorIdMsg">
			<span><spring:message code="errors.ajaxFragment.refLabel" arguments="${errorId}"/></span>
		</p>
	</c:if>
	<%-- show contents of error list, which may not be set. --%>
	<c:if test="${not empty errors}">
		<c:forEach items="${errors.errorMessages}" var="error">
 			${error}
 		<p />
		</c:forEach>
	</c:if>
</div>