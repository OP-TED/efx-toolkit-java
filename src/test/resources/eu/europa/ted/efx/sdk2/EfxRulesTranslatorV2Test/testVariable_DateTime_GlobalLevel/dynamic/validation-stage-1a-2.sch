<?xml version="1.0" encoding="UTF-8"?>
<pattern id="EFORMS-validation-stage-1a-2" xmlns="http://purl.oclc.org/dsdl/schematron">
    <rule context="/*">
        <assert id="R-VAR-DT1" role="ERROR" diagnostics="ND-Root_BT-00-StartTime" test="(boolean(for $__T in (current-dateTime()) return ($__T + xs:dayTimeDuration($now - dateTime(adjust-date-to-timezone(PathNode/StartTimeField/../StartDateField/xs:date(text()), ()), PathNode/StartTimeField/xs:time(text()))) &gt;= $__T + xs:dayTimeDuration('P0D')))) and (boolean(for $__T in (current-dateTime()) return ($__T + xs:dayTimeDuration($now - dateTime(adjust-date-to-timezone(PathNode/StartTimeField/../StartDateField/xs:date(text()), ()), PathNode/StartTimeField/xs:time(text()))) &lt; $__T + xs:dayTimeDuration('P1D'))))">rule|text|R-VAR-DT1</assert>
    </rule>
</pattern>
